package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

/* Creating a client doesn't connect it, so these need no broker. Pulsar's v5 builder can't be read back, so what each setting does is proved by behaviour, against a broker. */
@TestInstance(PER_CLASS)
class PulsarClientCreationTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `creating a client from an environment that sets every setting`() {

        val environment = Environment.from(
            configuration.brokerUrl.name to BROKER_URL,
            configuration.connectionTimeout.name to "4s",
            configuration.operationTimeout.name to "6s",
            configuration.consumerHandOverLimit.name to "3m",
            configuration.messageSizeLimit.name to "16MiB",
        )

        val created = catchingFailures { configuration.newClient(environment).close() }

        assertThat(created).isSuccess()
    }

    @Test
    fun `creating a client whose customiser changes what it built`() {

        val created = catchingFailures { configuration.newClient(Environment.from(configuration.brokerUrl.name to BROKER_URL)) { serviceUrl("pulsar://localhost:2") }.close() }

        assertThat(created).isSuccess()
    }

    @Test
    fun `attempting to create a client from refused settings builds nothing`() {

        var customised = false

        val attempt = catchingFailures { configuration.newClient(Environment.from(configuration.brokerUrl.name to "http://localhost:8080")) { customised = true } }

        assertThat(attempt).failedThrowing<ConfigurationRefused>()
        assertThat(customised).isEqualTo(false)
    }

    private companion object {
        // Nothing listens on port 1: creating a client never connects.
        const val BROKER_URL = "pulsar://localhost:1"
    }
}
