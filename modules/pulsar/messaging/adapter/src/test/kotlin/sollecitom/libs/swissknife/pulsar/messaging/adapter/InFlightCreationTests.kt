package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR
import sollecitom.libs.swissknife.logger.core.LoggingLevel.WARN
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/*
 * The creation a consumer or a producer keeps for itself: a caller cancelled while waiting leaves it in flight, for the next caller to take over or for close() to close what
 * it makes, and close() is final. Creations are plain futures the tests complete, and a caller cancelled is suspended waiting before it's cancelled, as it starts undispatched.
 */
@TestInstance(PER_CLASS)
class InFlightCreationTests {

    private val loggerName = InFlightCreationTests::class.java.name

    @Test
    suspend fun `creating after a cancelled caller left a creation that has since completed`(): Unit = coroutineScope {

        val creation = inFlightCreation()
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        left.complete("left in flight")

        val created = creation.created(create = { CompletableFuture.completedFuture("started anew") }) {}

        assertThat(created).isEqualTo("left in flight")
    }

    @Test
    suspend fun `creating after a creation failed`() {

        val creation = inFlightCreation()
        val failed = suspendCatchingFailures { creation.created(create = { CompletableFuture.failedFuture(IllegalStateException("refused")) }) {} }

        val created = creation.created(create = { CompletableFuture.completedFuture("started anew") }) {}

        assertThat(created).isEqualTo("started anew")
        assertThat(failed).failedThrowing<IllegalStateException>()
    }

    @Test
    suspend fun `creating after a close`() {

        val creation = inFlightCreation()
        val requests = AtomicInteger()
        creation.close()

        val attempt = suspendCatchingFailures { creation.created(create = { CompletableFuture.completedFuture("too late").also { requests.incrementAndGet() } }) {} }

        assertThat(attempt).failedThrowing<CancellationException>()
        assertThat(requests.get()).isEqualTo(0)
    }

    @Test
    suspend fun `closing while a creation is handed over`() {

        val closed = Collections.synchronizedList(mutableListOf<String>())
        val creation = inFlightCreation { made -> CompletableFuture.completedFuture(null).also { closed += made } }

        val attempt = suspendCatchingFailures { creation.created(create = { CompletableFuture.completedFuture("handed over") }) { creation.close() } }

        assertThat(attempt).failedThrowing<CancellationException>()
        assertThat(closed).containsExactly("handed over")
    }

    @Test
    suspend fun `closing a creation in flight whose close fails`(): Unit = coroutineScope {

        val failure = IllegalStateException("the broker refused the close")
        val creation = inFlightCreation { CompletableFuture.failedFuture<Void>(failure) }
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        creation.close()

        val (_, logs) = withCapturedLogs(loggerName = loggerName) { left.complete("left in flight") }

        val warning = logs.single { it.level == WARN }
        assertThat(warning.error).isEqualTo(failure)
        assertThat(warning.message).contains(DESCRIPTION)
    }

    @Test
    suspend fun `closing a creation in flight after its client closed`(): Unit = coroutineScope {

        val closeAttempts = AtomicInteger()
        val creation = inFlightCreation { CompletableFuture.failedFuture<Void>(PulsarClientException.AlreadyClosedException("Client already closed")).also { closeAttempts.incrementAndGet() } }
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        creation.close()

        val (_, logs) = withCapturedLogs(loggerName = loggerName) { left.complete("left in flight") }

        val warnings = logs.filter { it.level == WARN }
        assertThat(closeAttempts.get()).isEqualTo(1)
        assertThat(warnings).isEmpty()
    }

    @Test
    suspend fun `closing a creation in flight whose close fails fatally`(): Unit = coroutineScope {

        val fatal = LinkageError("a class that can't link")
        val creation = inFlightCreation { throw fatal }
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        creation.close()
        val uncaught = Collections.synchronizedList(mutableListOf<Throwable>())

        val (_, logs) = withCapturedLogs(loggerName = loggerName) { completingOnItsOwnThread(left, recordingUncaughtInto = uncaught) }

        val error = logs.single { it.level == ERROR }
        assertThat(error.error).isEqualTo(fatal)
        assertThat(uncaught).containsExactly(fatal)
    }

    private fun inFlightCreation(closeCreated: (String) -> CompletableFuture<*> = { CompletableFuture.completedFuture(null) }) = InFlightCreation(description = DESCRIPTION, logger = JvmLoggerFactory.logger(loggerName), takeOverWithin = 30.seconds, timeSource = TimeSource.Monotonic, closeCreated = closeCreated)

    // A thread of the test's own, whose uncaught-exception handler records what reaches it, so no process-wide handler changes.
    private fun completingOnItsOwnThread(creation: CompletableFuture<String>, recordingUncaughtInto: MutableList<Throwable>) {

        val thread = Thread { creation.complete("left in flight") }
        thread.setUncaughtExceptionHandler { _, failure -> recordingUncaughtInto += failure }
        thread.start()
        thread.join()
    }

    private companion object {
        const val DESCRIPTION = "the consumer of the test"
    }
}
