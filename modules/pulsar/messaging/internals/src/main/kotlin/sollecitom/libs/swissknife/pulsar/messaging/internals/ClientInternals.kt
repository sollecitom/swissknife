package sollecitom.libs.swissknife.pulsar.messaging.internals

import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.impl.PulsarClientImpl

/**
 * The message size limit this client was built with (`maxMessageUncompressedSize`), in bytes, or null when it was built without one. Pulsar's v5 client can't be read back, so it's
 * read from the v4 client inside it (`PulsarClientV5.v4Client`, private), then through v4's public configuration. Producers refuse values above it, so whatever a producer of this
 * client writes, a consumer of it accepts.
 */
fun PulsarClient.messageSizeLimit(): Reached<Long?> = reaching {
    val v4Client = javaClass.getDeclaredField(V4_CLIENT_FIELD).apply { isAccessible = true }.get(this) as PulsarClientImpl
    v4Client.configuration.maxMessageUncompressedSize
}

private const val V4_CLIENT_FIELD = "v4Client"
