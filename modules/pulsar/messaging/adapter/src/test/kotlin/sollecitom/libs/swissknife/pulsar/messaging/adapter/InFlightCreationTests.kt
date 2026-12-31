package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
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
import sollecitom.libs.swissknife.logger.core.LoggingLevel.WARN
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.CompletableFuture

/*
 * The creation a consumer or a producer keeps for itself: a caller cancelled while waiting leaves it in flight, for the next caller to take over or for close() to close what
 * it makes. Creations are plain futures the tests complete, and the caller cancelled is suspended waiting before it's cancelled, as it starts undispatched.
 */
@TestInstance(PER_CLASS)
class InFlightCreationTests {

    private val loggerName = InFlightCreationTests::class.java.name

    @Test
    suspend fun `creating while a creation a cancelled caller left is in flight`(): Unit = coroutineScope {

        val creation = InFlightCreation<String>(description = DESCRIPTION, logger = JvmLoggerFactory.logger(loggerName)) { CompletableFuture.completedFuture(null) }
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        left.complete("left in flight")

        val created = creation.created(create = { CompletableFuture.completedFuture("started anew") }) {}

        assertThat(created).isEqualTo("left in flight")
    }

    @Test
    suspend fun `creating after a creation failed`() {

        val creation = InFlightCreation<String>(description = DESCRIPTION, logger = JvmLoggerFactory.logger(loggerName)) { CompletableFuture.completedFuture(null) }
        val failed = suspendCatchingFailures { creation.created(create = { CompletableFuture.failedFuture(IllegalStateException("refused")) }) {} }

        val created = creation.created(create = { CompletableFuture.completedFuture("started anew") }) {}

        assertThat(created).isEqualTo("started anew")
        assertThat(failed).failedThrowing<IllegalStateException>()
    }

    @Test
    suspend fun `closing a creation in flight whose close fails`(): Unit = coroutineScope {

        val failure = IllegalStateException("the broker refused the close")
        val creation = InFlightCreation<String>(description = DESCRIPTION, logger = JvmLoggerFactory.logger(loggerName)) { CompletableFuture.failedFuture<Void>(failure) }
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

        val creation = InFlightCreation<String>(description = DESCRIPTION, logger = JvmLoggerFactory.logger(loggerName)) { CompletableFuture.failedFuture<Void>(PulsarClientException.AlreadyClosedException("Client already closed")) }
        val left = CompletableFuture<String>()
        launch(start = CoroutineStart.UNDISPATCHED) { creation.created(create = { left }) {} }.cancelAndJoin()
        creation.close()

        val (_, logs) = withCapturedLogs(loggerName = loggerName) { left.complete("left in flight") }

        val warnings = logs.filter { it.level == WARN }
        assertThat(warnings).isEmpty()
    }

    private companion object {
        const val DESCRIPTION = "the consumer of the test"
    }
}
