package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol

import org.apache.pulsar.client.api.v5.Message
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.LogEntry
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.ConsumerHealth
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import sollecitom.libs.swissknife.messaging.domain.message.Message as DomainMessage

/**
 * A message `receive()` handed over: decoded, with readable lineage. Its [value] is mapped from the decoded form when first read, so a mapping failure, a bug or a schema not
 * yet understood, surfaces there, to be retried in place, and never as a decoding failure.
 */
internal class PulsarReceivedMessage<RAW, DECODED, out VALUE>(
    override val id: PulsarMessageId,
    private val message: Message<RAW>,
    private val decoded: DECODED,
    private val read: (Message<RAW>, DECODED) -> VALUE,
    override val context: DomainMessage.Context,
    override val logEntry: LogEntry?,
    private val health: ConsumerHealth,
    private val acknowledgement: suspend () -> Unit,
) : ReceivedMessage<VALUE> {

    override val key: String? get() = message.key().orElse(null)
    override val rawData: ByteArray get() = message.data()
    override val value: VALUE by lazy { read(message, decoded) }
    override val publishedAt: Instant by lazy { message.publishTime().toKotlinInstant() }
    override val properties by lazy { ProtocolProperties.removeFrom(message.properties()) }

    // Every Pulsar message carries one, since producer_name is a required field of its metadata, so a missing one is loud.
    override val producerName by lazy { producerNameOf(message.producerName().orElseThrow { IllegalStateException("Pulsar delivered message $id with no producer name, a required field of its metadata") }) }

    override suspend fun acknowledge() = acknowledgement()

    // A processor retrying this message shows in its consumer's health detail, which stays ready, so an instance stuck on one message is visible.
    override fun processingFailed(failure: Throwable, attempt: Int, retryingIn: Duration) = health.processingRetrying(id, ConsumerHealth.Step.Processing, failure, attempt, retryingIn)

    override fun acknowledgementFailed(failure: Throwable, attempt: Int, retryingIn: Duration) = health.processingRetrying(id, ConsumerHealth.Step.Acknowledgement, failure, attempt, retryingIn)

    override fun processingEnded() = health.processingEnded(id)

    override fun toString() = "PulsarReceivedMessage(id: $id)"
}

/*
 * The name a producer was given, from the name Pulsar delivered: v5 names each segment's producer after the producer, with `-seg-<segment>` added, so that suffix is dropped. A
 * name that is nothing but the suffix stays as it was delivered.
 */
internal fun producerNameOf(delivered: String): Name = Name(delivered.replace(segmentProducerSuffix, "").ifBlank { delivered })

private val segmentProducerSuffix = Regex("-seg-\\d+$")
