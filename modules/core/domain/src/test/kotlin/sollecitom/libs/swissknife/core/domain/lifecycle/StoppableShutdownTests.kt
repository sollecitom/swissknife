package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class StoppableShutdownTests : LifecycleManager by LifecycleManager.standard {

    @Test
    fun `shutting down a component`() = runTest {

        val component = StoppingComponent()

        val (_, logs) = withCapturedLogs(loggerName = StoppingComponent::class.java.name) { stopAll { component.shutdown() } }

        assertThat(component.stopped).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    @Test
    fun `shutting down a component that fails to stop`() = runTest {

        val failure = IllegalStateException("Boom")
        val component = FailingComponent(failure)

        val (attempt, logs) = withCapturedLogs(loggerName = FailingComponent::class.java.name) { suspendCatchingFailures { stopAll { component.shutdown() } } }

        val failureLog = logs.single { it.level == ERROR }
        assertThat(attempt).failedThrowing<ShutdownFailedException>()
        assertThat(failureLog.error).isEqualTo(failure)
        assertThat(failureLog.message).contains("Failed to stop")
    }

    @Test
    fun `shutting down a component that logs with its own companion object`() = runTest {

        val component = SelfLoggingComponent()

        val (_, logs) = withCapturedLogsOf(component) { stopAll { component.shutdown() } }

        assertThat(logs).hasMessagesContaining("Stopping", "Stopping on its own", "Stopped")
    }

    @Test
    fun `shutting down a component that delegates its lifecycle`() = runTest {

        val stopping = StoppingComponent()
        val component = DelegatingComponent(starting = object : Startable {}, stopping = stopping)

        val (_, logs) = withCapturedLogs(loggerName = DelegatingComponent::class.java.name) { stopAll { component.shutdown() } }

        assertThat(stopping.stopped).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    private class StoppingComponent : Stoppable {

        var stopped = false

        override suspend fun stop() {

            stopped = true
        }
    }

    private class FailingComponent(private val failure: Exception) : Stoppable {

        override suspend fun stop() = throw failure
    }

    private class SelfLoggingComponent : Stoppable {

        override suspend fun stop() {

            logger.info { "Stopping on its own" }
        }

        companion object : Loggable()
    }

    // Delegating both lifecycle interfaces needs no overrides, because neither brings members of its own beyond start and stop.
    private class DelegatingComponent(starting: Startable, stopping: Stoppable) : Startable by starting, Stoppable by stopping
}
