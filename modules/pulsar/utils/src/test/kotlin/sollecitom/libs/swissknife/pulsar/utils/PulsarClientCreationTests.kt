package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.apache.pulsar.client.api.PulsarClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import java.util.concurrent.TimeUnit.SECONDS

/* Creating a client doesn't connect it, so these need no broker; each closes its client once it has read what the client was configured with. */
@TestInstance(PER_CLASS)
class PulsarClientCreationTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `creating a client from an environment that sets its timeouts`() {

        val environment = Environment.from(configuration.brokerUrl.name to BROKER_URL, configuration.connectionTimeout.name to "4s", configuration.operationTimeout.name to "6s", configuration.lookupTimeout.name to "8s")

        val client = configuration.newClient(environment)

        try {
            assertThat(client.configured("getConnectionTimeoutMs")).isEqualTo(4_000)
            assertThat(client.configured("getOperationTimeoutMs")).isEqualTo(6_000L)
            assertThat(client.configured("getLookupTimeoutMs")).isEqualTo(8_000L)
        } finally {
            client.close()
        }
    }

    @Test
    fun `creating a client from an environment that sets one of Pulsar's own settings`() {

        val environment = Environment.from(configuration.brokerUrl.name to BROKER_URL, "${configuration.settingsRoot}.numIoThreads" to "3")

        val client = configuration.newClient(environment)

        try {
            assertThat(client.configured("getNumIoThreads")).isEqualTo(3)
        } finally {
            client.close()
        }
    }

    @Test
    fun `creating a client whose customizer changes a typed setting`() {

        val environment = Environment.from(configuration.brokerUrl.name to BROKER_URL, configuration.operationTimeout.name to "6s")

        val client = configuration.newClient(environment) { operationTimeout(9, SECONDS) }

        try {
            assertThat(client.configured("getOperationTimeoutMs")).isEqualTo(9_000L)
        } finally {
            client.close()
        }
    }

    // Pulsar's client exposes what it was configured with only on its implementation, whose package the shaded artifacts relocate, so it's read by name.
    private fun PulsarClient.configured(getter: String): Any? = javaClass.getMethod("getConfiguration").invoke(this).let { configuration -> configuration.javaClass.getMethod(getter).invoke(configuration) }

    private companion object {
        // Any broker URL: creating a client never connects to it.
        const val BROKER_URL = "pulsar://localhost:6650"
    }
}
