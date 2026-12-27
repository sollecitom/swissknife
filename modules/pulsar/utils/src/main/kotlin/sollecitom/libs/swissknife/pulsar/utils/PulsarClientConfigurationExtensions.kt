package sollecitom.libs.swissknife.pulsar.utils

import org.apache.pulsar.client.api.ClientBuilder
import org.apache.pulsar.client.api.PulsarClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientSettings
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration

/**
 * A new Pulsar client, configured in [environment] where this configuration says: its settings, each at its default unless the environment sets it, then [customize].
 * [customize] changes the client's builder last, so what it sets wins over the environment and the defaults.
 */
fun PulsarClientConfiguration.newClient(environment: Environment, customize: ClientBuilder.() -> Unit = {}): PulsarClient = settings(environment).clientBuilder().apply(customize).build()

// Pulsar's other settings load first, so the typed settings, which they never repeat, are set on top of them.
private fun PulsarClientSettings.clientBuilder(): ClientBuilder = PulsarClient.builder()
    .loadConf(otherSettings)
    .brokerURI(brokerUrl)
    .connectionTimeout(connectionTimeout.inWholePulsarMilliseconds, MILLISECONDS)
    .operationTimeout(operationTimeout.inWholePulsarMilliseconds, MILLISECONDS)
    .lookupTimeout(lookupTimeout.inWholePulsarMilliseconds, MILLISECONDS)

// The settings accept only timeouts from 1ms to Int.MAX_VALUE milliseconds, so this is never 0 and never overflows.
private val Duration.inWholePulsarMilliseconds: Int get() = inWholeMilliseconds.toInt()
