package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.extensions.async.await
import sollecitom.libs.swissknife.messaging.domain.message.LogEntry
import sollecitom.libs.swissknife.messaging.domain.message.Message.Id
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import kotlin.time.Instant
import org.apache.pulsar.client.api.Consumer
import org.apache.pulsar.client.api.Message
import org.apache.pulsar.client.api.MessageIdAdv as PulsarMessageIdAdv

internal class PulsarReceivedMessage<out VALUE>(private val delegate: Message<VALUE>, private val consumer: Consumer<VALUE>) : ReceivedMessage<VALUE> {

    override val id: Id by lazy { (delegate.messageId as PulsarMessageIdAdv).adapted(topic = delegate.topicName.asTopicWithoutPartition()) }
    override val key: String? get() = delegate.key
    override val rawData: ByteArray get() = delegate.data
    override val value: VALUE get() = delegate.value
    override val publishedAt: Instant by lazy { Instant.fromEpochMilliseconds(delegate.publishTime) }
    override val properties by lazy { ProtocolProperties.removeFrom(delegate.properties) }
    override val context by lazy { MessageContextPropertiesSerde.deserialize(delegate.properties) }
    override val producerName by lazy { Name(delegate.producerName) }
    override val logEntry by lazy { delegate.logEntry() }

    override suspend fun acknowledge() = consumer.acknowledgeAsync(delegate).await()
}

/** The broker-entry metadata (PIP-70) the broker stamped on this message, in the log of its (partition) topic, or null when the broker stamps none. */
private fun Message<*>.logEntry(): LogEntry? {

    val index = index.orElse(null)
    val appendedAt = brokerPublishTime.orElse(null)?.let(Instant::fromEpochMilliseconds)
    if (index == null && appendedAt == null) return null
    return LogEntry.of(log = Name(topicName), index = index, appendedAt = appendedAt)
}

context(consumer: Consumer<VALUE>)
internal fun <VALUE> Message<VALUE>.toReceivedMessage(): ReceivedMessage<VALUE> = PulsarReceivedMessage(this, consumer)
