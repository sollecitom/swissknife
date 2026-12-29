package sollecitom.libs.swissknife.readiness.domain

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * These components' readiness, checked again and again, as a health endpoint checks it: each component has at most one check in flight, which every caller asking meanwhile joins, so callers never pile up checks.
 * Use [readinessProbes] to create one and keep it for as long as the readiness is checked; [close] it when done.
 *
 * Each check has the timeout the group was created with, from the moment it starts: a caller joining a check in flight waits at most what's left of it. At the timeout the check is cancelled and counts as failed.
 * A check that suspends ends then. A check truly blocked in a call keeps its thread until the call returns: meanwhile every caller is told at once that it's still blocked, and no other check of that component starts.
 *
 * The slot per component bounds the threads the checks hold to one per component. Each check's deadline runs on [Dispatchers.Default], off the view, so blocked checks holding every thread of the view never hold it back. The checks run on a view of [Dispatchers.IO] capped at the number of components, created with the group: it isolates them from the application's own IO load,
 * as the view's threads don't count against the limit of [Dispatchers.IO], so checks blocked on a stuck dependency can't starve the application's IO, nor can a busy application delay the checks. A check that switches to [Dispatchers.IO] itself leaves the view and loses that isolation.
 *
 * A check that throws fails with a reason naming only the failure's class, as the reason may be served over HTTP. The failure is logged as a warning once per check run, however many callers join it: with its stack trace the first time and whenever its class changes, in one line otherwise.
 * The logs therefore carry failure messages the reason leaves out. A fatal failure, such as running out of memory, reaches every caller. A caller cancelled while it waits, such as a client hanging up, leaves the check running for the others.
 */
class ReadinessProbes internal constructor(components: Iterable<ReadinessAware>, private val timeout: Duration, dispatcher: CoroutineDispatcher, private val deadlineDispatcher: CoroutineDispatcher, private val timeSource: TimeSource) : AutoCloseable {

    private val probes = components.toSet().map(::Probe)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    init {
        require(timeout.isPositive()) { "the readiness timeout must be positive but was $timeout" }
    }

    /** Each component's readiness, in the order the components came: each joins its component's check in flight, if any, or starts a new one. */
    suspend fun check(): List<ComponentReadiness> = coroutineScope { probes.map { probe -> async { ComponentReadiness(component = probe.component, result = probe.check()) } }.awaitAll() }

    // The first failure as soon as it comes, or null once every check passed.
    internal suspend fun firstFailure(): ReadinessCheckResult? = probes.map { probe -> flow { emit(probe.check()) } }.merge().firstOrNull { !it.passed }

    /** Cancels the checks in flight. A check truly blocked in a call keeps its thread until the call returns. Checking after closing fails at once. */
    override fun close() = scope.cancel()

    private inner class Probe(val component: ReadinessAware) {

        private val name get() = component.readinessCheckName.value
        private val inFlight = AtomicReference<Run?>(null)

        // Written only by the component's one check in flight.
        @Volatile private var lastThrown: KClass<out Throwable>? = null

        suspend fun check(): ReadinessCheckResult {

            while (true) {
                val current = inFlight.get()
                when {
                    current == null || current.job.isCompleted -> claim(current)?.let { return it.result() }
                    // Past the deadline even before its cancellation lands, which leaves no window for a late caller to wait on a check that can no longer answer in time.
                    current.job.isCancelled || current.startedAt.elapsedNow() >= timeout -> return ReadinessCheckResult.Failed("readiness check of '$name' is still blocked in a call started ${current.startedAt.elapsedNow()} ago")
                    else -> return current.result()
                }
            }
        }

        // Starts a check if this caller wins the slot from [current], or gives null for the caller to join the winner's.
        private fun claim(current: Run?): Run? {

            val run = Run(job = scope.async(start = CoroutineStart.LAZY) { checkCatchingFailures() }, startedAt = timeSource.markNow())
            if (!inFlight.compareAndSet(current, run)) {
                run.job.cancel()
                return null
            }
            run.job.invokeOnCompletion { inFlight.compareAndSet(run, null) }
            run.job.start()
            // Off the capped view, whose threads may all be held by blocked checks, which would hold the deadline back until they return.
            val deadline = scope.launch(deadlineDispatcher) {
                delay(timeout - run.startedAt.elapsedNow())
                run.job.cancel()
            }
            run.job.invokeOnCompletion { deadline.cancel() }
            return run
        }

        private suspend fun Run.result(): ReadinessCheckResult = withTimeoutOrNull(timeout - startedAt.elapsedNow()) { resultUnlessCancelled() } ?: when {
            scope.isActive -> ReadinessCheckResult.Failed("readiness check of '$name' timed out after $timeout")
            else -> ReadinessCheckResult.Failed("readiness check of '$name' stopped, as its probes were closed")
        }

        private suspend fun Run.resultUnlessCancelled(): ReadinessCheckResult? = try {
            job.await()
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        }

        private suspend fun checkCatchingFailures(): ReadinessCheckResult = suspendCatchingFailures { coroutineScope { component.readinessCheck(this) } }.onSuccess { lastThrown = null }.getOrElse { error -> threw(error) }

        private fun threw(error: Throwable): ReadinessCheckResult {

            log(error)
            return ReadinessCheckResult.Failed("readiness check of '$name' threw ${error::class.simpleName}")
        }

        private fun log(error: Throwable) {

            val previous = lastThrown
            lastThrown = error::class
            when (previous) {
                error::class -> logger.warn { "readiness check of '$name' threw ${error::class.qualifiedName} again: ${error.description()}" }
                else -> logger.warn(error) { "readiness check of '$name' threw" }
            }
        }
    }

    private class Run(val job: Deferred<ReadinessCheckResult>, val startedAt: TimeMark)

    companion object : Loggable()
}

/** A group of probes checking these components' readiness again and again, each check counting as failed if it doesn't answer within [timeout]; see [ReadinessProbes]. Keep the group for as long as the readiness is checked, and close it when done. */
fun Iterable<ReadinessAware>.readinessProbes(timeout: Duration): ReadinessProbes = readinessProbes(timeout = timeout, dispatcher = Dispatchers.IO.limitedParallelism(count().coerceAtLeast(1)), deadlineDispatcher = Dispatchers.Default, timeSource = TimeSource.Monotonic)

// For tests, which run checks and their deadlines in virtual time.
internal fun Iterable<ReadinessAware>.readinessProbes(timeout: Duration, dispatcher: CoroutineDispatcher, deadlineDispatcher: CoroutineDispatcher = dispatcher, timeSource: TimeSource): ReadinessProbes = ReadinessProbes(components = this, timeout = timeout, dispatcher = dispatcher, deadlineDispatcher = deadlineDispatcher, timeSource = timeSource)

