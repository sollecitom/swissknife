package sollecitom.libs.swissknife.micrometer.utils

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs

@TestInstance(PER_CLASS)
class MeterRegistryShutdownTests {

    @Test
    fun `shutting down a registry`() = runTest {

        val registry = SimpleMeterRegistry()

        val (_, logs) = withCapturedLogs(loggerName = MeterRegistry::class.java.name) { registry.shutdown() }

        assertThat(registry.isClosed).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    @Test
    fun `shutting down a registry that fails to close`() = runTest {

        val failure = IllegalStateException("Boom")
        val registry = FailingToCloseRegistry(failure)

        val (attempt, logs) = withCapturedLogs(loggerName = MeterRegistry::class.java.name) { runCatching { registry.shutdown() } }

        val failureLog = logs.single { it.level == ERROR }
        assertThat(attempt).isSuccess()
        assertThat(failureLog.error).isEqualTo(failure)
        assertThat(failureLog.message).contains("Failed to stop")
    }

    private class FailingToCloseRegistry(private val failure: Exception) : SimpleMeterRegistry() {

        override fun close() = throw failure
    }
}
