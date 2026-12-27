package sollecitom.libs.swissknife.pulsar.utils

import org.apache.pulsar.client.api.ClientBuilder
import org.apache.pulsar.client.api.PulsarClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration

/**
 * A new Pulsar client, configured in [environment] where this configuration says: its default settings, then the environment's, then [customize].
 * [customize] changes the client's builder last, so what it sets wins over the environment and the defaults.
 */
fun PulsarClientConfiguration.newClient(environment: Environment, customize: ClientBuilder.() -> Unit = {}): PulsarClient = PulsarClient.builder().brokerURI(brokerUrl(environment)).loadConf(settings(environment)).apply(customize).build()
