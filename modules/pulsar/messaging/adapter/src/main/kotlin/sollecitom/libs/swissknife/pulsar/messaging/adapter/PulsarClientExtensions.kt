package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import org.apache.pulsar.client.api.ConsumerBuilder
import org.apache.pulsar.client.api.ProducerBuilder

/** Subscribes to [topics]. Refuses a scalable topic, which this client can't address. */
fun <V> ConsumerBuilder<V>.topics(vararg topics: Topic): ConsumerBuilder<V> = topic(*topics.map { it.clientTopicName() }.toTypedArray())

/** Subscribes to [topics]. Refuses a scalable topic, which this client can't address. */
fun <V> ConsumerBuilder<V>.topics(topics: Set<Topic>): ConsumerBuilder<V> = topic(*topics.map { it.clientTopicName() }.toTypedArray())

/** Produces to [topic]. Refuses a scalable topic, which this client can't address. */
fun <V> ProducerBuilder<V>.topic(topic: Topic): ProducerBuilder<V> = topic(topic.clientTopicName())

private fun Topic.clientTopicName(): String {

    require(kind != Topic.Kind.Scalable) { "Topic '${fullName.value}' is ${kind.protocol.value}:// (scalable), which this Pulsar client doesn't support: it accepts ${Topic.Kind.Persistent.protocol.value}:// or ${Topic.Kind.NonPersistent.protocol.value}:// topics" }
    return fullName.value
}
