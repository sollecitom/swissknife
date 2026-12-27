package sollecitom.libs.swissknife.pulsar.utils

import org.apache.pulsar.client.api.ClientBuilder
import org.apache.pulsar.client.api.PulsarClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.utils.readiness.PulsarReadinessCheck
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck

/**
 * A Pulsar client configured in [environment] under [configurationRoot], as [PulsarClientConfiguration] describes, paired with its readiness check.
 * [customize] changes the client's builder last, so what it sets wins over the environment and the defaults.
 */
fun ClientAndCheck.Companion.pulsarClient(environment: Environment, configurationRoot: String, customize: ClientBuilder.() -> Unit = {}): ClientAndCheck<PulsarClient> {

    val configuration = PulsarClientConfiguration(configurationRoot)
    val client = PulsarClient.builder().brokerURI(configuration.brokerUrl(environment)).loadConf(configuration.settings(environment)).apply(customize).build()
    return ClientAndCheck(client, PulsarReadinessCheck(client))
}
