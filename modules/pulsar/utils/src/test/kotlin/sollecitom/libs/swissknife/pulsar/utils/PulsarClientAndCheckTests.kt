package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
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
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarClientAndCheckTests : LifecycleManager by LifecycleManager.standard {

    private val pulsar = newPulsarContainer().apply { start() }
    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `creating a client from an environment pointing at a running broker`() = test {

        val environment = Environment.from(mapOf(configuration.brokerUrl to pulsar.pulsarBrokerUrl))

        val readiness = configuration.newClient(environment).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client customised in code`() = test {

        val environment = Environment.from(mapOf(configuration.brokerUrl to UNREACHABLE_BROKER_URL))

        val readiness = configuration.newClient(environment) { serviceUrl(pulsar.pulsarBrokerUrl) }.withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `pairing a client with its readiness check`() = test {

        val client = configuration.newClient(Environment.from(mapOf(configuration.brokerUrl to pulsar.pulsarBrokerUrl)))

        val paired = client.withReadinessCheck()

        assertThat(paired.value).isSameInstanceAs(client)
        assertThat(paired.checkReadinessAndShutdown()).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `a client that can't reach its broker isn't ready`() = test {

        val environment = Environment.from(mapOf(configuration.brokerUrl to UNREACHABLE_BROKER_URL))

        val readiness = configuration.newClient(environment) { lookupTimeout(GIVING_UP_AFTER.inWholeMilliseconds.toInt(), MILLISECONDS) }.withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @AfterAll
    fun stopPulsar() = pulsar.stop()

    private suspend fun ClientAndCheck<PulsarClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness() }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // Nothing listens on port 1, so a client using this URL is never ready.
        const val UNREACHABLE_BROKER_URL = "pulsar://localhost:1"

        // How long a client that can't reach its broker keeps looking the topic up before its readiness check fails: short, so the test is quick.
        val GIVING_UP_AFTER = 1.seconds
    }
}
