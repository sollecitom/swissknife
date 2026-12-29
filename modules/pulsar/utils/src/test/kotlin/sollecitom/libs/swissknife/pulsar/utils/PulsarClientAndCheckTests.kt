package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import kotlinx.coroutines.coroutineScope
import org.apache.pulsar.client.api.v5.PulsarClient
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
    fun `a client that can't reach its broker isn't ready once its operation timeout is up`() = test {

        val environment = Environment.from(configuration.brokerUrl.name to UNREACHABLE_BROKER_URL, configuration.operationTimeout.name to OPERATION_TIMEOUT.toString())
        val client = configuration.newClient(environment).withReadinessCheck()

        val readiness = client.checkReadiness(timeout = LONGER_THAN_OPERATION_TIMEOUT)

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Failed("failed to reach 'Apache Pulsar' as part of a readiness check"))
        stopAll { client.shutdown() }
    }

    @Test
    fun `a closed client isn't ready once the readiness timeout is up`() = test {

        val client = configuration.newClient(Environment.from(mapOf(configuration.brokerUrl to pulsar.pulsarBrokerUrl))).apply { close() }

        val readiness = client.withReadinessCheck().checkReadiness(timeout = READINESS_TIMEOUT)

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Failed("readiness check of 'Apache Pulsar' timed out after $READINESS_TIMEOUT"))
    }

    @AfterAll
    fun stopPulsar() = pulsar.stop()

    private suspend fun ClientAndCheck<PulsarClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness(timeout = LONG_ENOUGH) }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // Nothing listens on port 1, so a client using this URL is never ready.
        const val UNREACHABLE_BROKER_URL = "pulsar://localhost:1"

        // The client's operation timeout, which lookups use, short here so a client that can't reach its broker gives up quickly.
        val OPERATION_TIMEOUT = 2.seconds

        // Long enough that only the client's operation timeout can end the check: the readiness timeout firing would give a different failure.
        val LONGER_THAN_OPERATION_TIMEOUT = 15.seconds

        // Longer than a check of a running broker takes, so only the check's own result decides.
        val LONG_ENOUGH = 10.seconds

        // How long a check that never answers runs before it counts as failed: short, so the test is quick.
        val READINESS_TIMEOUT = 1.seconds
    }
}
