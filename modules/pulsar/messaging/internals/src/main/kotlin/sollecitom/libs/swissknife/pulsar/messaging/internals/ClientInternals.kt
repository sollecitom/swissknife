package sollecitom.libs.swissknife.pulsar.messaging.internals

import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.impl.PulsarClientImpl
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The message size limit this client was built with (`maxMessageUncompressedSize`), in bytes, or null when it was built without one. Pulsar's v5 client can't be read back, so it's
 * read from the v4 client inside it (`PulsarClientV5.v4Client`, private), then through v4's public configuration. Producers refuse values above it, so whatever a producer of this
 * client writes, a consumer of it accepts.
 */
fun PulsarClient.messageSizeLimit(): Reached<Long?> = reaching { v4Client().configuration.maxMessageUncompressedSize }

/** The broker URL this client connects to, read the same way: whatever set it last, a setting or a customiser, it's the one the client uses. */
fun PulsarClient.serviceUrl(): Reached<String> = reaching { v4Client().configuration.serviceUrl }

/** How long this client waits for one operation on the broker (`operationTimeoutMs`), read the same way. */
fun PulsarClient.operationTimeout(): Reached<Duration> = reaching { v4Client().configuration.operationTimeoutMs.milliseconds }

private fun PulsarClient.v4Client(): PulsarClientImpl = javaClass.getDeclaredField(V4_CLIENT_FIELD).apply { isAccessible = true }.get(this) as PulsarClientImpl

private const val V4_CLIENT_FIELD = "v4Client"
