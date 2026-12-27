package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isTrue
import org.apache.pulsar.client.api.PulsarClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.test.utils.execution.utils.test

@TestInstance(PER_CLASS)
class PulsarClientShutdownTests : LifecycleManager by LifecycleManager.standard {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `shutting down a client held with its readiness check`() = test {

        val client = ClientAndCheck.pulsarClient(Environment.from(mapOf(configuration.brokerUrl to UNREACHABLE_BROKER_URL)), configuration = configuration)

        val (_, logs) = withCapturedLogs(loggerName = PulsarClient::class.java.name) { stopAll { client.shutdown() } }

        assertThat(client.value.isClosed).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    private companion object {
        // Nothing listens on port 1. The client never connects before it's shut down, so no broker is needed.
        const val UNREACHABLE_BROKER_URL = "pulsar://localhost:1"
    }
}
