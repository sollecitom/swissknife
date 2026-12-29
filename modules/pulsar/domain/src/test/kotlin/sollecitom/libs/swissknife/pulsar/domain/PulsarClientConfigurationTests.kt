package sollecitom.libs.swissknife.pulsar.domain

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import kotlin.time.Duration.Companion.minutes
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
        assertThat(settings.consumerHandOverLimit).isEqualTo(PulsarClientConfiguration.defaultConsumerHandOverLimit)
        assertThat(settings.messageSizeLimit).isEqualTo(5L * 1024 * 1024)
    }

    @Test
    fun `reading every setting the environment sets, with its unit`() {

        val environment = environment(
            configuration.connectionTimeout.environmentName to "5s",
            configuration.operationTimeout.environmentName to "10s",
            configuration.consumerHandOverLimit.environmentName to "5m",
            configuration.messageSizeLimit.environmentName to "16MiB",
        )

        val settings = configuration.settings(environment)

        assertThat(settings.connectionTimeout).isEqualTo(5.seconds)
        assertThat(settings.operationTimeout).isEqualTo(10.seconds)
        assertThat(settings.consumerHandOverLimit).isEqualTo(5.minutes)
        assertThat(settings.messageSizeLimit).isEqualTo(16L * 1024 * 1024)
    }

    @Test
    fun `a secure broker URL is accepted`() {

        val settings = configuration.settings(Environment.from(configuration.brokerUrl.environmentName to "pulsar+ssl://broker:6651"))

        assertThat(settings.brokerUrl).isEqualTo(URI("pulsar+ssl://broker:6651"))
    }

    @Test
    fun `attempting to read a broker URL of another scheme names the accepted ones`() {

        val attempt = catchingFailures { configuration.settings(Environment.from(configuration.brokerUrl.environmentName to "http://broker:8080")) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "pulsar.broker.url", value = "http://broker:8080", accepts = "`pulsar://` or `pulsar+ssl://`"))
    }

    @Test
    fun `attempting to read a message size limit of nothing, beyond a GiB, or without its unit`() {

        val refusals = listOf("0B", "2GiB").map { limit -> catchingFailures { configuration.settings(environment(configuration.messageSizeLimit.environmentName to limit)) } }
        val bare = catchingFailures { configuration.settings(environment(configuration.messageSizeLimit.environmentName to "5242880")) }

        assertThat(refusals[0]).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "pulsar.message.size.limit", value = "0", accepts = ACCEPTED_SIZES))
        assertThat(refusals[1]).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "pulsar.message.size.limit", value = "${2L * 1024 * 1024 * 1024}", accepts = ACCEPTED_SIZES))
        assertThat(bare).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "pulsar.message.size.limit"))
    }

    @Test
    fun `attempting to read settings with several problems names them all at once`() {

        val environment = Environment.from(configuration.operationTimeout.environmentName to "0s", configuration.consumerHandOverLimit.environmentName to "30d")

        val attempt = catchingFailures { configuration.settings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            MissingValue(setting = "pulsar.broker.url"),
            OutOfRange(setting = "pulsar.operation.timeout", value = "0s", accepts = ACCEPTED_TIMEOUTS),
            OutOfRange(setting = "pulsar.consumer.hand.over.limit", value = "30d", accepts = ACCEPTED_TIMEOUTS),
        )
    }

    @Test
    fun `attempting to read a timeout without its unit`() {

        val attempt = catchingFailures { configuration.settings(environment(configuration.connectionTimeout.environmentName to "30")) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "pulsar.connection.timeout"))
    }

    @Test
    fun `keys an earlier version read are reported, not refused, by default`() {

        val environment = environment("PULSAR_LOOKUP_TIMEOUT" to "10s", "PULSAR_CONFIGURATION_NUM_IO_THREADS" to "4")

        val attempt = catchingFailures { configuration.settings(environment) }

        assertThat(attempt).isSuccess()
    }

    @Test
    fun `keys an earlier version read are refused under a root that refuses unknown keys`() {

        val strict = PulsarClientConfiguration(root = "pulsar", unknownKeys = UnknownKeys.Refuse)

        val attempt = catchingFailures { strict.settings(environment("PULSAR_LOOKUP_TIMEOUT" to "10s")) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "pulsar-lookup-timeout", root = "pulsar"))
    }

    @Test
    fun `reading settings beside a key under the root that names no setting`() {

        val attempt = catchingFailures { configuration.settings(environment("PULSAR_BROKER_PORT" to "tcp://10.0.0.1:6650", "pulsar.allocator.pooled" to "true")) }

        assertThat(attempt).isSuccess()
    }

    private fun environment(vararg entries: Pair<String, String>) = Environment.from(configuration.brokerUrl.environmentName to BROKER_URL, *entries)

    private companion object {
        // Any broker URL: reading the settings never connects to it.
        const val BROKER_URL = "pulsar://localhost:6650"

        // The range every Pulsar timeout accepts, as a refusal states it.
        const val ACCEPTED_TIMEOUTS = "at least 1ms and at most 24d 20h 31m 23.647s"

        // The range the message size limit accepts, in bytes, as a refusal states it.
        const val ACCEPTED_SIZES = "at least 1 and at most 1073741824"
    }
}
