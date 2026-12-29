package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownFailedException
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.ConcurrentLinkedQueue

@TestInstance(PER_CLASS)
class ServiceModulesLifecycleTests : LifecycleManager by LifecycleManager.standard {

    @Test
    fun `starting modules`() = runTest {

        val started = ConcurrentLinkedQueue<String>()
        val modules = setOf(RecordingModule("payments", started = started), RecordingModule("accounts", started = started), RecordingModule("deposits", started = started))

        modules.start()

        assertThat(started.toList()).containsExactly("accounts", "deposits", "payments")
    }

    @Test
    fun `starting a module`() = runTest {

        val module = RecordingModule("payments")

        val (_, logs) = withCapturedLogsOf(module) { setOf(module).start() }

        assertThat(logs).hasMessagesContaining("Started")
    }

    @Test
    fun `starting modules when one fails to start`() = runTest {

        val started = ConcurrentLinkedQueue<String>()
        val failure = IllegalStateException("Boom")
        val modules = setOf(RecordingModule("payments", started = started), RecordingModule("deposits", started = started, failureToStart = failure), RecordingModule("accounts", started = started))

        val attempt = suspendCatchingFailures { modules.start() }

        assertThat(attempt).failedThrowing<IllegalStateException>().isEqualTo(failure)
        assertThat(started.toList()).containsExactly("accounts")
    }

    @Test
    fun `shutting down modules`() = runTest {

        val stopped = ConcurrentLinkedQueue<String>()
        val modules = setOf(RecordingModule("deposits", stopped = stopped), RecordingModule("accounts", stopped = stopped), RecordingModule("payments", stopped = stopped))

        stopAll { modules.shutdown() }

        assertThat(stopped.toList()).containsExactly("payments", "deposits", "accounts")
    }

    @Test
    fun `shutting down a module`() = runTest {

        val module = RecordingModule("payments")

        val (_, logs) = withCapturedLogsOf(module) { stopAll { setOf(module).shutdown() } }

        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    @Test
    fun `shutting down modules when one fails to stop`() = runTest {

        val stopped = ConcurrentLinkedQueue<String>()
        val modules = setOf(RecordingModule("payments", stopped = stopped), RecordingModule("deposits", stopped = stopped, failureToStop = IllegalStateException("Boom")), RecordingModule("accounts", stopped = stopped))

        val attempt = suspendCatchingFailures { stopAll { modules.shutdown() } }

        assertThat(attempt).failedThrowing<ShutdownFailedException>()
        assertThat(stopped.toList()).containsExactly("payments", "accounts")
    }

    private class RecordingModule(name: String, private val started: MutableCollection<String> = mutableListOf(), private val stopped: MutableCollection<String> = mutableListOf(), private val failureToStart: Exception? = null, private val failureToStop: Exception? = null) : ServiceModule {

        override val name = Name(name)

        override suspend fun start() {

            failureToStart?.let { throw it }
            started += name.value
        }

        override suspend fun stop() {

            failureToStop?.let { throw it }
            stopped += name.value
        }
    }
}
