package sollecitom.libs.swissknife.pulsar.utils

import assertk.assertThat
import assertk.assertions.isFailure
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
import eu.rekawek.toxiproxy.model.ToxicDirection
import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.test.utils.BlackHoleEndpoint
import sollecitom.libs.swissknife.pulsar.test.utils.ProxiedPulsar
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/* Each timeout reaches the client, proved by behaviour, since Pulsar's v5 builder can't be read back. */
@TestInstance(PER_CLASS)
class PulsarClientTimeoutTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `the connection timeout bounds the TCP connect`() = test(timeout = 60.seconds) {

        BlackHoleEndpoint.open().use { endpoint ->
            val environment = Environment.from(configuration.brokerUrl.name to "pulsar://${endpoint.host}:${endpoint.port}", configuration.connectionTimeout.name to "1s", configuration.operationTimeout.name to "6s")
            configuration.newClient(environment).use { client ->

                val attempt = suspendCatchingFailures { client.newProducer(Schema.string()).topic(newTopic()).createAsync().await() }

                // Netty's default connect timeout is longer than the operation timeout, so only the configured one can time the connect out before the operation gives up.
                assertThat(attempt).isFailure()
                val causes = generateSequence(attempt.exceptionOrNull()) { it.cause }.take(16).toList()
                assertThat(causes.any { it.javaClass.name == NETTY_CONNECT_TIMEOUT }).isTrue()
            }
        }
    }

    @Test
    fun `the operation timeout bounds a request once connected`() = test(timeout = 120.seconds) {

        ProxiedPulsar.start().use { proxied ->
            val environment = Environment.from(configuration.brokerUrl.name to proxied.brokerUrl, configuration.operationTimeout.name to "3s")
            val (warmUpTopic, stalledTopic) = proxied.pulsar.admin().use { admin -> List(2) { newTopic().also { admin.scalableTopics().createScalableTopic(it, 1) } } }
            configuration.newClient(environment).use { client ->
                val warmUp = suspendCatchingFailures { client.newProducer(Schema.string()).topic(warmUpTopic).createAsync().await().async().close().await() }
                assertThat(warmUp).isSuccess()
                proxied.proxy.toxics().timeout("stall", ToxicDirection.DOWNSTREAM, 0)
                val started = TimeSource.Monotonic.markNow()

                val attempt = suspendCatchingFailures { client.newProducer(Schema.string()).topic(stalledTopic).createAsync().await() }
                val elapsed = started.elapsedNow()

                assertThat(attempt).isFailure()
                assertThat(elapsed).isGreaterThanOrEqualTo(3.seconds)
                assertThat(elapsed).isLessThan(30.seconds)
            }
        }
    }

    private fun newTopic() = "topic://public/default/${UUID.randomUUID()}"

    private companion object {
        const val NETTY_CONNECT_TIMEOUT = "io.netty.channel.ConnectTimeoutException"
    }
}
