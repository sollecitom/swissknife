package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName
import org.apache.pulsar.client.api.ConsumerBuilder
import org.apache.pulsar.client.api.ProducerBuilder

/** Subscribes to [topics]. Refuses a kind of topic this client can't address, such as a scalable one or one of an unrecognised kind. */
fun <V> ConsumerBuilder<V>.topics(vararg topics: Topic): ConsumerBuilder<V> = topic(*topics.map { it.clientTopicName() }.toTypedArray())

/** Subscribes to [topics]. Refuses a kind of topic this client can't address, such as a scalable one or one of an unrecognised kind. */
fun <V> ConsumerBuilder<V>.topics(topics: Set<Topic>): ConsumerBuilder<V> = topic(*topics.map { it.clientTopicName() }.toTypedArray())

/** Produces to [topic]. Refuses a kind of topic this client can't address, such as a scalable one or one of an unrecognised kind. */
fun <V> ProducerBuilder<V>.topic(topic: Topic): ProducerBuilder<V> = topic(topic.clientTopicName())
