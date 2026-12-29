package sollecitom.libs.swissknife.pulsar.utils

import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.PulsarClientBuilder
import org.apache.pulsar.client.api.v5.config.ConnectionPolicy
import org.apache.pulsar.client.api.v5.config.MemorySize
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientSettings
import kotlin.time.toJavaDuration

/**
 * A new Pulsar client, configured in [environment] where this configuration says: its settings, each at its default unless the environment sets it, then [customize], which
 * changes the builder after them, for what has no setting, such as TLS and authentication. Replacing the connection policy replaces the connection timeout with it.
 * The message size limit is applied last, so no customisation can undo it: every value our producers write is one our consumers accept.
 */
fun PulsarClientConfiguration.newClient(environment: Environment, customize: PulsarClientBuilder.() -> Unit = {}): PulsarClient {

    val settings = settings(environment)
    return settings.clientBuilder().apply(customize).maxMessageUncompressedSize(MemorySize.ofBytes(settings.messageSizeLimit)).build()
}

private fun PulsarClientSettings.clientBuilder(): PulsarClientBuilder = PulsarClient.builder()
    .brokerURI(brokerUrl)
    .connectionPolicy(ConnectionPolicy.builder().connectionTimeout(connectionTimeout.toJavaDuration()).build())
    .operationTimeout(operationTimeout.toJavaDuration())
