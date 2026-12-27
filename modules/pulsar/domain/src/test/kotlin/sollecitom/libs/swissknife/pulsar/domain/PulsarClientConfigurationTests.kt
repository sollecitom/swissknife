package sollecitom.libs.swissknife.pulsar.domain

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment

@TestInstance(PER_CLASS)
class PulsarClientConfigurationTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `reading the client settings from an environment that sets none`() {

        val settings = configuration.settings(Environment.EMPTY)

        assertThat(settings).isEqualTo(PulsarClientConfiguration.defaultSettings)
    }

    @Test
    fun `reading the client settings from an environment that sets one with a default`() {

        val environment = Environment.from("PULSAR_CONFIGURATION_OPERATION_TIMEOUT_MS" to "5000")

        val settings = configuration.settings(environment)

        assertThat(settings).isEqualTo(PulsarClientConfiguration.defaultSettings + ("operationTimeoutMs" to "5000"))
    }

    @Test
    fun `the default settings are settings Pulsar knows`() {

        val unknown = PulsarClientConfiguration.defaultSettings.keys - PulsarClientSettings.names

        assertThat(unknown).isEmpty()
    }
}
