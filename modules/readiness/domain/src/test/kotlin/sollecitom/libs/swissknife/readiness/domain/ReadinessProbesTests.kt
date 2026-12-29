package sollecitom.libs.swissknife.readiness.domain

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.each
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.core.LoggingLevel.WARN
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/* Each test runs its probes on a dispatcher of its own scheduler, in virtual time, except the race, which needs real threads. */
@TestInstance(PER_CLASS)
class ReadinessProbesTests {

    @Test
    fun `probing a component from many callers at once`() = test {

        val checks = AtomicInteger()
        val component = readinessAware("racing broker") {
            checks.incrementAndGet()
            awaitCancellation()
        }

        val results = listOf(component).readinessProbes(timeout = REAL_TIMEOUT).use { probes -> (1..RACING_CALLERS).map { async(Dispatchers.Default) { probes.check().single().result } }.awaitAll() }

        assertThat(checks.get()).isEqualTo(1)
        assertThat(results.distinct()).containsExactly(ReadinessCheckResult.Failed("readiness check of 'racing broker' timed out after $REAL_TIMEOUT"))
    }

    @Test
    fun `probing a component twice while its check is in flight`() = runTest {

        val checks = AtomicInteger()
        val answer = CompletableDeferred<Unit>()
        val component = readinessAware("broker") {
            checks.incrementAndGet()
            answer.await()
            ReadinessCheckResult.Failed("unreachable")
        }

        probesOf(component).use { probes ->
            val first = async { probes.check() }
            val second = async { probes.check() }
            runCurrent()
            answer.complete(Unit)

            assertThat(first.await().single().result).isEqualTo(ReadinessCheckResult.Failed("unreachable"))
            assertThat(second.await().single().result).isSameInstanceAs(first.await().single().result)
            assertThat(checks.get()).isEqualTo(1)
        }
    }

    @Test
    fun `a caller hanging up while it waits on a check others wait on too`() = runTest {

        val answer = CompletableDeferred<Unit>()
        val component = readinessAware("broker") {
            answer.await()
            ReadinessCheckResult.Passed
        }

        probesOf(component).use { probes ->
            val leaving = async { probes.check() }
            val staying = async { probes.check() }
            runCurrent()
            leaving.cancel()
            runCurrent()
            answer.complete(Unit)

            assertThat(staying.await().single().result).isEqualTo(ReadinessCheckResult.Passed)
        }
    }

    @Test
    fun `probing a component whose check is still blocked past its deadline`() = runTest {

        val checks = AtomicInteger()
        val unblock = CompletableDeferred<Unit>()
        val component = readinessAware("blocked broker") {
            checks.incrementAndGet()
            withContext(NonCancellable) { unblock.await() }
            ReadinessCheckResult.Passed
        }

        probesOf(component).use { probes ->
            val first = probes.check()
            advanceTimeBy(LATER)
            val second = probes.check()

            assertThat(first.single().result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'blocked broker' timed out after $TIMEOUT"))
            assertThat(second.single().result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'blocked broker' is still blocked in a call started ${TIMEOUT + LATER} ago"))
            assertThat(checks.get()).isEqualTo(1)
            unblock.complete(Unit)
        }
    }

    @Test
    fun `probing a component past its deadline before the deadline's cancellation lands`() = runTest {

        val checks = AtomicInteger()
        val component = readinessAware("late broker") {
            checks.incrementAndGet()
            awaitCancellation()
        }
        // A scheduler nobody advances, so the deadline never gets to cancel the check.
        val stalledDeadlines = StandardTestDispatcher(TestCoroutineScheduler())

        listOf(component).readinessProbes(timeout = TIMEOUT, dispatcher = StandardTestDispatcher(testScheduler), deadlineDispatcher = stalledDeadlines, timeSource = testScheduler.timeSource).use { probes ->
            probes.check()
            val late = probes.check()

            assertThat(late.single().result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'late broker' is still blocked in a call started $TIMEOUT ago"))
            assertThat(checks.get()).isEqualTo(1)
        }
    }

    @Test
    fun `probing a component again once its blocked check returned`() = runTest {

        val checks = AtomicInteger()
        val unblock = CompletableDeferred<Unit>()
        val component = readinessAware("blocked broker") {
            checks.incrementAndGet()
            withContext(NonCancellable) { unblock.await() }
            ReadinessCheckResult.Passed
        }

        probesOf(component).use { probes ->
            probes.check()
            unblock.complete(Unit)
            advanceUntilIdle()
            val afterwards = probes.check()

            assertThat(afterwards.single().result).isEqualTo(ReadinessCheckResult.Passed)
            assertThat(checks.get()).isEqualTo(2)
        }
    }

    @Test
    fun `probing again a component whose suspending check timed out`() = runTest {

        val checks = AtomicInteger()
        val cancelled = CompletableDeferred<Unit>()
        val component = readinessAware("silent broker") {
            checks.incrementAndGet()
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }

        probesOf(component).use { probes ->
            probes.check()
            advanceUntilIdle()
            val afterwards = probes.check()

            assertThat(cancelled.isCompleted).isTrue()
            assertThat(afterwards.single().result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'silent broker' timed out after $TIMEOUT"))
            assertThat(checks.get()).isEqualTo(2)
        }
    }

    @Test
    fun `several callers waiting on a check that throws`() = runTest {

        val failure = IllegalStateException("broken client at broker-1")
        val answer = CompletableDeferred<Unit>()
        val component = readinessAware("throwing broker") {
            answer.await()
            throw failure
        }

        val (results, logs) = withCapturedLogsOf(ReadinessProbes) {
            probesOf(component).use { probes ->
                val callers = (1..WAITING_CALLERS).map { async { probes.check().single().result } }
                runCurrent()
                answer.complete(Unit)
                callers.awaitAll()
            }
        }

        val componentLogs = logs.filter { it.message.contains("'throwing broker'") }
        assertThat(results).each { it.isEqualTo(ReadinessCheckResult.Failed("readiness check of 'throwing broker' threw IllegalStateException")) }
        assertThat(componentLogs.map { it.level }).containsExactly(WARN)
        // Compared by class and message: coroutines in debug mode may rethrow a copy carrying the recovered stack trace.
        assertThat(componentLogs.single().error).isNotNull().isInstanceOf<IllegalStateException>().prop(Throwable::message).isEqualTo(failure.message)
    }

    @Test
    fun `probing a component whose check keeps throwing`() = runTest {

        val failures = ArrayDeque(listOf(IllegalStateException("first"), IllegalStateException("second"), IllegalArgumentException("third")))
        val component = readinessAware("flaky broker") { throw failures.removeFirst() }

        val (_, logs) = withCapturedLogsOf(ReadinessProbes) { probesOf(component).use { probes -> repeat(3) { probes.check() } } }

        val componentLogs = logs.filter { it.message.contains("'flaky broker'") }
        assertThat(componentLogs.map { it.error?.message }).containsExactly("first", null, "third")
        assertThat(componentLogs[1].message).isEqualTo("readiness check of 'flaky broker' threw java.lang.IllegalStateException again: second")
    }

    @Test
    fun `a check whose own work is cancelled while it runs`() = runTest {

        val component = readinessAware("broker") { throw kotlinx.coroutines.CancellationException("the client's call was cancelled") }

        val result = probesOf(component).use { probes -> probes.check().single().result }

        assertThat(result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'broker' threw CancellationException"))
    }

    @Test
    fun `a check that fails with an error`() = runTest {

        val component = readinessAware("broker") { throw OutOfMemoryError("no memory left") }

        val attempts = probesOf(component).use { probes -> (1..WAITING_CALLERS).map { async { runCatching { probes.check() } } }.awaitAll() }

        assertThat(attempts).each { it.transform { attempt -> attempt.exceptionOrNull() }.isNotNull().isInstanceOf<OutOfMemoryError>() }
    }

    @Test
    fun `a check that isn't implemented yet beside one that passes`() = runTest {

        val unfinished = readinessAware("unfinished broker") { TODO("check the broker") }
        val ready = readinessAware("ready broker") { ReadinessCheckResult.Passed }

        val results = probesOf(unfinished, ready).use { probes -> probes.check().map { it.result } }

        assertThat(results).containsExactly(ReadinessCheckResult.Failed("readiness check of 'unfinished broker' threw NotImplementedError"), ReadinessCheckResult.Passed)
    }

    @Test
    fun `closing the probes while a check is in flight`() = runTest {

        val cancelled = CompletableDeferred<Unit>()
        val component = readinessAware("broker") {
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val probes = probesOf(component)

        val waiting = async { probes.check().single().result }
        runCurrent()
        probes.close()
        val result = waiting.await()

        assertThat(cancelled.isCompleted).isTrue()
        assertThat(result).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'broker' stopped, as its probes were closed"))
    }

    private fun TestScope.probesOf(vararg components: ReadinessAware, timeout: Duration = TIMEOUT) = components.toList().readinessProbes(timeout = timeout, dispatcher = StandardTestDispatcher(testScheduler), timeSource = testScheduler.timeSource)

    private fun TestScope.advanceTimeBy(duration: Duration) = testScheduler.advanceTimeBy(duration)

    private fun readinessAware(name: String, check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = Name(name)
        override val readinessCheck = check
    }

    private companion object {
        // Each check's timeout, in virtual time.
        val TIMEOUT = 5.seconds

        // How long after a check's timeout a later probe comes, in virtual time.
        val LATER = 30.seconds

        // Real time, long enough for every racing caller to arrive while the check is in flight.
        val REAL_TIMEOUT = 1.seconds

        // Enough callers starting at once on several threads that a slot claimed without a compare-and-set would start more than one check.
        const val RACING_CALLERS = 64

        // Several callers joining one check.
        const val WAITING_CALLERS = 3
    }
}
