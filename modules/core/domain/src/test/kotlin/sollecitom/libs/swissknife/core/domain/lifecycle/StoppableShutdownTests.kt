package sollecitom.libs.swissknife.core.domain.lifecycle

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.cancellation.CancellationException

@TestInstance(PER_CLASS)
class StoppableShutdownTests {

    private val logs = ConcurrentLinkedQueue<LogEntry>()

    init {
        JvmLoggerFactory.configure {
            val previous = loggingFunction
            loggingFunction = Log { entry ->
                logs += entry
                previous(entry)
            }
        }
    }

    @Test
    fun `shutting down a component`() = runTest {

        val component = StoppingComponent()

        component.shutdown()

        val messages = logs.of(component).map(LogEntry::message)
        assertThat(component.stopped).isTrue()
        assertThat(messages).hasSize(2)
        assertThat(messages[0]).contains("Stopping")
        assertThat(messages[1]).contains("Stopped")
    }

    @Test
    fun `shutting down a component that fails to stop`() = runTest {

        val failure = IllegalStateException("Boom")
        val component = FailingComponent(failure)

        val attempt = runCatching { component.shutdown() }

        val failureLog = logs.of(component).single { it.level == ERROR }
        assertThat(attempt).isSuccess()
        assertThat(failureLog.error).isEqualTo(failure)
        assertThat(failureLog.message).contains("Failed to stop")
    }

    @Test
    fun `shutting down a component whose stopping is cancelled`() = runTest {

        val component = CancelledComponent()

        val attempt = runCatching { component.shutdown() }

        assertThat(attempt).failedThrowing<CancellationException>()
    }

    private fun Collection<LogEntry>.of(component: Stoppable) = filter { it.loggerName == component::class.java.name }

    private class StoppingComponent : Stoppable {

        var stopped = false

        override suspend fun stop() {

            stopped = true
        }
    }

    private class FailingComponent(private val failure: Exception) : Stoppable {

        override suspend fun stop() = throw failure
    }

    private class CancelledComponent : Stoppable {

        override suspend fun stop() = throw CancellationException("Cancelled")
    }
}
