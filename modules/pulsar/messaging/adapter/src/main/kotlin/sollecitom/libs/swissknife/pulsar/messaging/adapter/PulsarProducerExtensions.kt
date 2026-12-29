package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.MessageContextPropertiesSerde
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.adapted
import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.MessageIdAdv
import org.apache.pulsar.client.api.Producer

suspend fun <VALUE> Producer<VALUE>.produce(message: Message<VALUE>): Message.Id {

    val contextProperties = MessageContextPropertiesSerde.serialize(message.context)
    val builder = newMessage().value(message.value).properties(message.properties + contextProperties)
    message.key?.let(builder::key)
    return (builder.sendAsync().await() as MessageIdAdv).adapted(topic = Topic.parse(topic))
}