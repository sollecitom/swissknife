package sollecitom.libs.swissknife.pulsar.messaging.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.asDeferred
import org.apache.pulsar.client.api.v5.PulsarClientException
import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import sollecitom.libs.swissknife.logger.core.Logger
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicReference

/**
 * The creation of one Pulsar consumer or producer at a time, kept by its owner rather than by whoever waits for it. v5 goes on creating after the future it returned is
 * cancelled, and closes what it was creating only when the creation fails, so a caller cancelled while waiting would leave a consumer holding its segments, or a producer
 * holding its name, until the client closes. Here a cancelled caller leaves the creation in flight: the next caller takes it over, and [close] closes what it makes. A close that
 * fails is logged with [logger], naming [description].
 */
internal class InFlightCreation<CREATED : Any>(private val description: String, private val logger: Logger, private val closeCreated: (CREATED) -> CompletableFuture<*>) {

    private val inFlight = AtomicReference<CompletableFuture<CREATED>?>()
    private val closing = AtomicReference<CompletableFuture<*>>(CompletableFuture.completedFuture(null))

    /**
     * What the creation in flight makes, or what [create] starts when none is, handed to [store] before the creation leaves the slot, so the owner holds it at every moment.
     * One caller at a time. It's awaited without cancelling it, unlike kotlinx's `await()`, so a caller cancelled meanwhile leaves it in flight; a [close] while it's being
     * handed over cancels the caller instead, as the owner is closing it.
     */
    suspend fun created(create: () -> CompletableFuture<CREATED>, store: (CREATED) -> Unit): CREATED {

        currentCoroutineContext().ensureActive()
        val creating = inFlight.get()?.takeUnless { it.isCompletedExceptionally } ?: started(create())
        val created = creating.asDeferred().await()
        store(created)
        if (!inFlight.compareAndSet(creating, null)) throw CancellationException("$description was closed while it was handed over")
        return created
    }

    /** Closes what the creation in flight makes, as soon as it's made, without waiting for it: [awaitClosed] does. */
    fun close() {

        val abandoned = inFlight.getAndSet(null) ?: return
        val closed = abandoned.closedOnceCreated()
        closing.updateAndGet { earlier -> CompletableFuture.allOf(earlier, closed) }
    }

    /** Returns once everything [close] found in flight is closed, or failed to close, which is logged. The caller bounds the wait. */
    suspend fun awaitClosed() {
        closing.get().asDeferred().await()
    }

    // A creation that fails is dropped at once, so the next caller starts a new one rather than taking over the failure.
    private fun started(creating: CompletableFuture<CREATED>): CompletableFuture<CREATED> {

        inFlight.set(creating)
        creating.whenComplete { _, failure -> if (failure != null) { inFlight.compareAndSet(creating, null) } }
        return creating
    }

    // One that fails makes nothing to close: v5 closes its own parts then.
    private fun CompletableFuture<CREATED>.closedOnceCreated(): CompletableFuture<Unit> = handle { created, _ -> created }.thenCompose { created -> created?.let(closeCreated)?.thenApply {} ?: CompletableFuture.completedFuture(Unit) }.handle { _, failure -> if (failure != null) { logCloseFailure((failure as? CompletionException)?.cause ?: failure) } }

    // A client closed first has closed what it made already, so its refusal is no news.
    private fun logCloseFailure(failure: Throwable) {

        if (failure.isAlreadyClosed()) {
            logger.debug(failure) { "Didn't close $description, as its Pulsar client had closed it already" }
        } else {
            logger.warn(failure) { "Failed to close $description" }
        }
    }

    // v5 can pass on v4's own exception unwrapped, and the v4 API isn't on this module's classpath: it's matched by name.
    private fun Throwable.isAlreadyClosed() = (sequenceOf(this) + causes).any { it is PulsarClientException.AlreadyClosedException || it.javaClass.name == V4_ALREADY_CLOSED }

    private companion object {
        const val V4_ALREADY_CLOSED = "org.apache.pulsar.client.api.PulsarClientException\$AlreadyClosedException"
    }
}
