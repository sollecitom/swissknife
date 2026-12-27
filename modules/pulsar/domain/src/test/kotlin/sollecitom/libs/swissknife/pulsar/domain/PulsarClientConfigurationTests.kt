package sollecitom.libs.swissknife.pulsar.domain

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.SetTwice
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarClientConfigurationTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `reading the client settings from an environment that sets only the broker`() {

        val settings = configuration.settings(environment())

        assertThat(settings.brokerUrl).isEqualTo(URI(BROKER_URL))
        assertThat(settings.connectionTimeout).isEqualTo(PulsarClientConfiguration.defaultConnectionTimeout)
        assertThat(settings.operationTimeout).isEqualTo(PulsarClientConfiguration.defaultOperationTimeout)
        assertThat(settings.lookupTimeout).isEqualTo(PulsarClientConfiguration.defaultLookupTimeout)
        assertThat(settings.otherSettings).isEqualTo(emptyMap())
    }

    @Test
    fun `reading timeouts the environment sets with their units`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "5s", configuration.operationTimeout.environmentName to "10s", configuration.lookupTimeout.environmentName to "15s")

        val settings = configuration.settings(environment)

        assertThat(settings.connectionTimeout).isEqualTo(5.seconds)
        assertThat(settings.operationTimeout).isEqualTo(10.seconds)
        assertThat(settings.lookupTimeout).isEqualTo(15.seconds)
    }

    @Test
    fun `reading a changed operation timeout beside the lookup timeout`() {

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
    fun `printing settings that carry a credential`() {

        val environment = environment("PULSAR_CONFIGURATION_AUTH_PARAMS" to CREDENTIAL)

        val printed = configuration.settings(environment).toString()

        assertThat(printed).contains("authParams")
        assertThat(printed).doesNotContain(CREDENTIAL)
    }

    @Test
    fun `attempting to set a timeout both by its key and by Pulsar's own name`() {

        val environment = environment(configuration.operationTimeout.environmentName to "10s", "PULSAR_CONFIGURATION_OPERATION_TIMEOUT_MS" to "5000")

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(SetTwice(setting = "pulsar.operation.timeout", otherName = "pulsar.configuration.operationTimeoutMs"))
    }

    @Test
    fun `attempting to set the broker by Pulsar's own name`() {

        val environment = environment("PULSAR_CONFIGURATION_SERVICE_URL" to BROKER_URL)

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(SetTwice(setting = "pulsar.broker.url", otherName = "pulsar.configuration.serviceUrl"))
    }

    @Test
    fun `attempting to read settings with several problems, an unknown Pulsar setting among them`() {

        val environment = Environment.from(configuration.lookupTimeout.environmentName to "0s", configuration.operationTimeout.environmentName to "10s", "PULSAR_CONFIGURATION_OPERATION_TIMEOUT_MS" to "5000", "PULSAR_CONFIGURATION_NUM_IO_THREADZ" to "4")

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            UnknownSetting(key = "pulsar-configuration-num-io-threadz", root = "pulsar.configuration"),
            MissingValue(setting = "pulsar.broker.url"),
            SetTwice(setting = "pulsar.operation.timeout", otherName = "pulsar.configuration.operationTimeoutMs"),
            OutOfRange(setting = "pulsar.lookup.timeout", value = "0s", accepts = ACCEPTED_TIMEOUTS),
        )
    }

    @Test
    fun `attempting to read a timeout without its unit`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "30")

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "pulsar.connection.timeout"))
    }

    @Test
    fun `attempting to read timeouts below a millisecond and beyond an Int of milliseconds`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "500us", configuration.operationTimeout.environmentName to "30d")

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            OutOfRange(setting = "pulsar.connection.timeout", value = "500us", accepts = ACCEPTED_TIMEOUTS),
            OutOfRange(setting = "pulsar.operation.timeout", value = "30d", accepts = ACCEPTED_TIMEOUTS),
        )
    }

    @Test
    fun `reading settings beside a key under the root that names no setting`() {

        val environment = environment("PULSAR_BROKER_PORT" to "tcp://10.0.0.1:6650", "pulsar.allocator.pooled" to "true")

        val attempt = runCatching { configuration.settings(environment) }

        assertThat(attempt).isSuccess()
    }

    @Test
    fun `attempting to read settings beside a key under a root that refuses unknown keys`() {

        val strict = PulsarClientConfiguration(root = "pulsar", unknownKeys = UnknownKeys.Refuse)
        val environment = environment("PULSAR_OPERATION_TIMOUT" to "10s")

        val attempt = runCatching { strict.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "pulsar-operation-timout", root = "pulsar"))
    }

    private fun environment(vararg entries: Pair<String, String>) = Environment.from(configuration.brokerUrl.environmentName to BROKER_URL, *entries)

    private companion object {
        // Any broker URL: reading the settings never connects to it.
        const val BROKER_URL = "pulsar://localhost:6650"

        // A value standing for a credential in Pulsar's authentication parameters.
        const val CREDENTIAL = "token:not-a-real-secret"

        // The range every Pulsar timeout accepts, as a refusal states it.
        const val ACCEPTED_TIMEOUTS = "at least 1ms and at most 24d 20h 31m 23.647s"
    }
}
