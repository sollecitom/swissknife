package sollecitom.libs.swissknife.pulsar.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.messageContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarClientConfigurationTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `reading the client settings from an environment that sets only the broker`() {

        val settings = configuration.settings(environment())

        assertThat(settings).isEqualTo(
            PulsarClientSettings(
                brokerUrl = URI(BROKER_URL),
                connectionTimeout = PulsarClientConfiguration.defaultConnectionTimeout,
                operationTimeout = PulsarClientConfiguration.defaultOperationTimeout,
                lookupTimeout = PulsarClientConfiguration.defaultLookupTimeout,
                otherSettings = emptyMap(),
            )
        )
    }

    @Test
    fun `reading timeouts the environment sets with their units`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "5s", configuration.operationTimeout.environmentName to "10s", configuration.lookupTimeout.environmentName to "15s")

        val settings = configuration.settings(environment)

        assertThat(listOf(settings.connectionTimeout, settings.operationTimeout, settings.lookupTimeout)).isEqualTo(listOf(5.seconds, 10.seconds, 15.seconds))
    }

    @Test
    fun `changing the operation timeout leaves the lookup timeout at its own value`() {

        val environment = environment(configuration.operationTimeout.environmentName to "10s")

        val settings = configuration.settings(environment)

        assertThat(settings.lookupTimeout).isEqualTo(PulsarClientConfiguration.defaultLookupTimeout)
    }

    @Test
    fun `reading a timeout given by Pulsar's own name, in milliseconds`() {

        val environment = environment("PULSAR_CONFIGURATION_OPERATION_TIMEOUT_MS" to "5000")

        val settings = configuration.settings(environment)

        assertThat(settings.operationTimeout).isEqualTo(5.seconds)
    }

    @Test
    fun `reading Pulsar's own settings that have no key here`() {

        val environment = environment("PULSAR_CONFIGURATION_NUM_IO_THREADS" to "4")

        val settings = configuration.settings(environment)

        assertThat(settings.otherSettings).isEqualTo(mapOf("numIoThreads" to "4"))
    }

    @Test
    fun `a timeout given both by its key and by Pulsar's own name is refused`() {

        val environment = environment(configuration.operationTimeout.environmentName to "10s", "PULSAR_CONFIGURATION_OPERATION_TIMEOUT_MS" to "5000")

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'pulsar.operation.timeout' and 'pulsar.configuration.operationTimeoutMs' set the same setting")
    }

    @Test
    fun `a broker given both by its key and by Pulsar's own name is refused`() {

        val environment = environment("PULSAR_CONFIGURATION_SERVICE_URL" to BROKER_URL)

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'pulsar.broker.url' and 'pulsar.configuration.serviceUrl' set the same setting")
    }

    @Test
    fun `every problem is named at once`() {

        val environment = Environment.from(configuration.lookupTimeout.environmentName to "0s", "PULSAR_CONFIGURATION_NUM_IO_THREADZ" to "4")

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("unknown configuration properties under 'pulsar.configuration'")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("missing configuration value for 'pulsar.broker.url'")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'pulsar.lookup.timeout' must be positive")
    }

    @Test
    fun `a key under the root that names no setting is refused`() {

        val environment = environment("PULSAR_OPERATION_TIMOUT" to "10s")

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'pulsar-operation-timout' names no setting under 'pulsar'")
    }

    @Test
    fun `a timeout without its unit is refused`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "30")

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("invalid configuration value for 'pulsar.connection.timeout'")
    }

    @Test
    fun `a timeout too long for Pulsar is refused`() {

        val environment = environment(configuration.operationTimeout.environmentName to "30d")

        val reading = runCatching { configuration.settings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'pulsar.operation.timeout' must be positive and at most")
    }

    private fun environment(vararg entries: Pair<String, String>) = Environment.from(configuration.brokerUrl.environmentName to BROKER_URL, *entries)

    private companion object {
        // Any broker URL: reading the settings never connects to it.
        const val BROKER_URL = "pulsar://localhost:6650"
    }
}
