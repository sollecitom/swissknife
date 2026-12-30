package sollecitom.libs.swissknife.pulsar.utils

import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.PulsarClientBuilder
import org.apache.pulsar.client.api.v5.config.ConnectionPolicy
import org.apache.pulsar.client.api.v5.config.MemorySize
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientSettings
import java.util.WeakHashMap
import kotlin.time.Duration
import kotlin.time.toJavaDuration

/**
 * A new Pulsar client, configured in [environment] where this configuration says: its settings, each at its default unless the environment sets it, then [customize], which
 * changes the builder after them, for what has no setting, such as TLS and authentication. Replacing the connection policy replaces the connection timeout with it.
 * The message size limit is applied last, so no customisation can undo it: every value our producers write is one our consumers accept.
 */
fun PulsarClientConfiguration.newClient(environment: Environment, customize: PulsarClientBuilder.() -> Unit = {}): PulsarClient {

    val settings = settings(environment)
    return settings.clientBuilder().apply(customize).maxMessageUncompressedSize(MemorySize.ofBytes(settings.messageSizeLimit)).build().also { ClientSettings.remember(it, settings) }
}

/**
 * How long this client's consumers may have a subscribe refused as busy before they warn: the client's setting when [PulsarClientConfiguration.newClient] built it, otherwise
 * the setting's default. Pulsar never sees this setting, so the client can't be asked for it: it's remembered for each client that function builds, for as long as the client lives.
 */
val PulsarClient.consumerHandOverLimit: Duration get() = ClientSettings.of(this)?.consumerHandOverLimit ?: PulsarClientConfiguration.defaultConsumerHandOverLimit

private object ClientSettings {

    private val byClient = WeakHashMap<PulsarClient, PulsarClientSettings>()

    @Synchronized
    fun remember(client: PulsarClient, settings: PulsarClientSettings) {
        byClient[client] = settings
    }

    @Synchronized
    fun of(client: PulsarClient): PulsarClientSettings? = byClient[client]
}

private fun PulsarClientSettings.clientBuilder(): PulsarClientBuilder = PulsarClient.builder()
    .brokerURI(brokerUrl)
    .connectionPolicy(ConnectionPolicy.builder().connectionTimeout(connectionTimeout.toJavaDuration()).build())
    .operationTimeout(operationTimeout.toJavaDuration())
