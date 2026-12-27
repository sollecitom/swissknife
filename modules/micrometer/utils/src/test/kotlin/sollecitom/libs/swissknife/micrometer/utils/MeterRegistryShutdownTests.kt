package sollecitom.libs.swissknife.micrometer.utils

import assertk.assertThat
import assertk.assertions.isTrue
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs

@TestInstance(PER_CLASS)
class MeterRegistryShutdownTests : LifecycleManager by LifecycleManager.standard {

    @Test
    fun `shutting down a registry`() = runTest {

        val registry = SimpleMeterRegistry()

        val (_, logs) = withCapturedLogs(loggerName = MeterRegistry::class.java.name) { stopAll { registry.shutdown() } }

        assertThat(registry.isClosed).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }
}
