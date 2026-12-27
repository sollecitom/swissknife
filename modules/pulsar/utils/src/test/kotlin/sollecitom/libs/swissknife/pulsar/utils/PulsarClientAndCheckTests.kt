package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.coroutineScope
import org.apache.pulsar.client.api.PulsarClient
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import sollecitom.libs.swissknife.test.utils.execution.utils.test

@TestInstance(PER_CLASS)
class PulsarClientAndCheckTests : LifecycleManager by LifecycleManager.standard {

    private val pulsar = newPulsarContainer().apply { start() }
    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `creating a client from an environment pointing at a running broker`() = test {

        val environment = Environment.from(mapOf(configuration.brokerUrl to pulsar.pulsarBrokerUrl))

        val readiness = ClientAndCheck.pulsarClient(environment, configuration = configuration).checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client customised in code`() = test {

        val environment = Environment.from(mapOf(configuration.brokerUrl to UNREACHABLE_BROKER_URL))

        val readiness = ClientAndCheck.pulsarClient(environment, configuration = configuration) { serviceUrl(pulsar.pulsarBrokerUrl) }.checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @AfterAll
    fun stopPulsar() = pulsar.stop()

    private suspend fun ClientAndCheck<PulsarClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness() }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // Nothing listens on port 1, so a client using this URL is never ready.
        const val UNREACHABLE_BROKER_URL = "pulsar://localhost:1"
    }
}
