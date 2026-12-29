package sollecitom.libs.swissknife.pulsar.messaging.adapter

import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.v5.Producer
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.MessageContextPropertiesSerde
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.segmentPosition

/**
 * Sends [message] with its key, properties and lineage, suspending until the broker has it, and returns where it was written. Throws [PulsarClientUnsupported] if the position
 * can't be read from what Pulsar returned: the message was then published, and the Pulsar client in use isn't the one swissknife was built against.
 */
suspend fun <VALUE> Producer<VALUE>.produce(message: Message<VALUE>): Message.Id {

    val contextProperties = MessageContextPropertiesSerde.serialize(message.context)
    val builder = async().newMessage().value(message.value).properties(message.properties + contextProperties)
    message.key?.let(builder::key)
    val sent = builder.send().await()
    return when (val position = sent.segmentPosition()) {
        is Reached.Applied -> with(position.value) { PulsarMessageId(topic = Topic.parse(topic()), segment = segment, ledger = ledger, entry = entry, batchIndex = batchIndex) }
        is Reached.Refused -> throw PulsarClientUnsupported("read where a produced message was written", position.cause)
    }
}
