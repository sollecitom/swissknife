package sollecitom.libs.swissknife.pulsar.domain

import java.net.URI
import kotlin.time.Duration

/**
 * What a Pulsar client is created from: the [brokerUrl], its timeouts, how long a consumer may wait for a hand-over before it warns, and the [messageSizeLimit] in bytes.
 * [PulsarClientConfiguration.settings] reads them from an environment.
 */
class PulsarClientSettings internal constructor(val brokerUrl: URI, val connectionTimeout: Duration, val operationTimeout: Duration, val consumerHandOverLimit: Duration, val messageSizeLimit: Long) {

    override fun toString() = "Pulsar client settings: broker $brokerUrl, connection timeout $connectionTimeout, operation timeout $operationTimeout, consumer hand-over limit $consumerHandOverLimit, message size limit $messageSizeLimit bytes"
}
