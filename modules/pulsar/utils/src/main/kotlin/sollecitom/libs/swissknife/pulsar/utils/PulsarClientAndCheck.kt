package sollecitom.libs.swissknife.pulsar.utils

import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.ClientBuilder
import org.apache.pulsar.client.api.PulsarClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.lifecycle.logShutdown
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.utils.readiness.PulsarReadinessCheck
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck

/**
 * A Pulsar client configured in [environment] where [configuration] says, paired with its readiness check.
 * [customize] changes the client's builder last, so what it sets wins over the environment and the defaults.
 */
fun ClientAndCheck.Companion.pulsarClient(environment: Environment, configuration: PulsarClientConfiguration, customize: ClientBuilder.() -> Unit = {}): ClientAndCheck<PulsarClient> {

    val client = PulsarClient.builder().brokerURI(configuration.brokerUrl(environment)).loadConf(configuration.settings(environment)).apply(customize).build()
    return ClientAndCheck(client, PulsarReadinessCheck(client))
}

/**
 * Closes this client gracefully, logging under the name of [PulsarClient] that it's stopping, then that it stopped or failed to stop. A failure is logged and swallowed; cancellation is rethrown.
 * It's on the pair, not on [PulsarClient], because the client's own `shutdown()` member would win over an extension of the same name, and that one closes abruptly, logs nothing and throws.
 * It logs under the interface's name because the implementation's is relocated by Pulsar's shaded artifacts.
 */
suspend fun ClientAndCheck<PulsarClient>.shutdown() = JvmLoggerFactory.logger(PulsarClient::class.java.name).logShutdown { value.closeAsync().await() }
