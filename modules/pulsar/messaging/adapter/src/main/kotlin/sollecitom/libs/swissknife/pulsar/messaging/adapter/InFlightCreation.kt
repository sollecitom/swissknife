package sollecitom.libs.swissknife.pulsar.messaging.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.asDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.PulsarClientException
import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import sollecitom.libs.swissknife.kotlin.failure.policy.fatalFailure
import sollecitom.libs.swissknife.logger.core.Logger
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The creation of one Pulsar consumer or producer at a time, kept by its owner rather than by whoever waits for it. v5 goes on creating after the future it returned is
 * cancelled, and closes what it was creating only when the creation fails, so a caller cancelled while waiting would leave a consumer holding its segments, or a producer
 * holding its name, until the client closes. Here a cancelled caller leaves the creation in flight, and the next caller takes it over if it has completed or started less than
 * [takeOverWithin] ago, by [timeSource]; an older one is abandoned, closed once it completes, and a new one starts in its place. [close] is final: it closes what the creation in
 * flight makes, and nothing is created after it. A close that fails is logged with [logger], naming [description]; a fatal one is logged as an error and handed to the thread's
 * uncaught-exception handler, as nothing above a future's callback can handle it.
 */
internal class InFlightCreation<CREATED : Any>(private val description: String, private val logger: Logger, private val takeOverWithin: Duration, private val timeSource: TimeSource, private val closeCreated: (CREATED) -> CompletableFuture<*>) {

    private val state = AtomicReference<State<CREATED>>(State.Idle(closing = CompletableFuture.completedFuture(Unit)))

    /**
     * What the creation in flight makes, or what [create] starts in its place, handed to [store] before the creation leaves the slot, so the owner holds it at every moment.
     * It's awaited without cancelling it, unlike kotlinx's `await()`, so a caller cancelled meanwhile leaves it in flight; a [close] while it's being handed over cancels the
     * caller instead, as the owner is closing it, and so does a [close] before it starts.
     */
    suspend fun created(create: () -> CompletableFuture<CREATED>, store: (CREATED) -> Unit): CREATED {

        val inFlight = inFlight(create)
        val created = inFlight.creating.asDeferred().await()
        store(created)
        if (!state.compareAndSet(inFlight, State.Idle(inFlight.closing))) { throw CancellationException("$description was closed while it was handed over") }
        return created
    }

    /** Closes what the creation in flight makes, as soon as it's made, without waiting for it: [awaitClosed] does. Final: nothing is created after it. */
    fun close() {

        val closed = CompletableFuture<Unit>()
        val previous = state.getAndUpdate { current -> if (current is State.Closed) current else State.Closed(closing = CompletableFuture.allOf(current.closing, closed)) }
        if (previous !is State.Closed) { closed.completeWhen(previous.closedOnceCreated()) }
    }

    /** Returns once everything closed in flight, by [close] or by abandoning a creation too old to take over, is closed, or failed to close, which is logged. The caller bounds the wait. */
    suspend fun awaitClosed() {
        state.get().closing.asDeferred().await()
    }

    // The slot is claimed before anything is created, so only the claimant creates and a close always sees it. Callers take turns (the producer's lock, a consumer topic's one
    // pump): two waiting on one creation at once would have the second's hand-over fail as if it had been closed.
    private suspend fun inFlight(create: () -> CompletableFuture<CREATED>): State.InFlight<CREATED> {

        while (true) {
            currentCoroutineContext().ensureActive()
            val current = state.get()
            if (current is State.Closed) { throw CancellationException("$description was closed") }
            if (current is State.InFlight && current.canBeTakenOver()) { return current }
            val abandoned = CompletableFuture<Unit>()
            val claimed = State.InFlight(creating = CompletableFuture<CREATED>(), startedAt = timeSource.markNow(), closing = CompletableFuture.allOf(current.closing, abandoned))
            if (state.compareAndSet(current, claimed)) {
                abandoned.completeWhen(current.closedOnceCreated())
                claimed.start(create)
                return claimed
            }
        }
    }

    // A failed creation is never taken over, and an unfinished one only while it's younger than the limit, so a creation that never completes doesn't hold every later caller.
    private fun State.InFlight<CREATED>.canBeTakenOver() = !creating.isCompletedExceptionally && (creating.isDone || startedAt.elapsedNow() < takeOverWithin)

    // Run as a future's step, so whatever create() throws fails the creation rather than leaving it unfinished.
    private fun State.InFlight<CREATED>.start(create: () -> CompletableFuture<CREATED>) {
        CompletableFuture.completedFuture(Unit).thenCompose { create() }.whenComplete { created, failure -> if (failure == null) { creating.complete(created) } else { creating.completeExceptionally(failure) } }
    }

    // Only a creation in flight has anything to close.
    private fun State<CREATED>.closedOnceCreated(): CompletableFuture<Unit> = if (this is State.InFlight) creating.closedOnceCreated() else CompletableFuture.completedFuture(Unit)

    // One that fails makes nothing to close, as v5 closes its own parts then. Never fails: a close that fails is reported.
    private fun CompletableFuture<CREATED>.closedOnceCreated(): CompletableFuture<Unit> {

        val created = handle { created, _ -> created }
        val closed = created.thenCompose { made -> made?.let(closeCreated)?.thenApply {} ?: CompletableFuture.completedFuture(Unit) }
        return closed.handle { _, failure -> if (failure != null) { reportCloseFailure(failure) } }
    }

    // A client closed first has closed what it made already, so its refusal is no news.
    private fun reportCloseFailure(failure: Throwable) {

        val fatal = failure.fatalFailure
        val cause = (failure as? CompletionException)?.cause ?: failure
        when {
            fatal != null -> reportFatal(fatal)
            cause.isAlreadyClosed() -> logger.debug(cause) { "Didn't close $description, as its Pulsar client had closed it already" }
            else -> logger.warn(cause) { "Failed to close $description" }
        }
    }

    private fun reportFatal(fatal: Throwable) {

        logger.error(fatal) { "A fatal failure while closing $description" }
        val thread = Thread.currentThread()
        thread.uncaughtExceptionHandler.uncaughtException(thread, fatal)
    }

    // v5 can pass on v4's own exception unwrapped, and the v4 API isn't on this module's classpath: it's matched by name.
    private fun Throwable.isAlreadyClosed() = (sequenceOf(this) + causes).any { it is PulsarClientException.AlreadyClosedException || it.javaClass.name == V4_ALREADY_CLOSED }

    private fun CompletableFuture<Unit>.completeWhen(done: CompletableFuture<Unit>) {
        done.whenComplete { _, _ -> complete(Unit) }
    }

    // Every state carries what closing what was in flight before it takes: all of it, as each step folds what it closes into what it carries on.
    private sealed interface State<out CREATED> {

        val closing: CompletableFuture<*>

        class Idle(override val closing: CompletableFuture<*>) : State<Nothing>

        class InFlight<CREATED>(val creating: CompletableFuture<CREATED>, val startedAt: TimeMark, override val closing: CompletableFuture<*>) : State<CREATED>

        class Closed(override val closing: CompletableFuture<*>) : State<Nothing>
    }

    private companion object {
        const val V4_ALREADY_CLOSED = "org.apache.pulsar.client.api.PulsarClientException\$AlreadyClosedException"
    }
}

/**
 * Waits until what [creations] closed in flight is closed, up to [within] for them all; past it, warns with [logger] that [owner] stopped first, as each is still closed once its
 * creation and its close complete. A zero wait waits for nothing, by choice, so it doesn't warn.
 */
internal suspend fun awaitCreationsClosed(creations: Collection<InFlightCreation<*>>, within: Duration, logger: Logger, owner: String) {

    if (!within.isPositive()) return
    withTimeoutOrNull(within) { creations.forEach { it.awaitClosed() } } ?: logger.warn { "$owner stopped after waiting $within for what was still being created, or closed, to finish closing; it's closed once its creation and its close complete" }
}
