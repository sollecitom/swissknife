package sollecitom.libs.swissknife.pulsar.json.utils

import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.json.serialization.asPulsarSchema
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarStreamConsumerOptions
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultConsumerCustomization
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultProducerCustomization
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newJsonMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newMessageProducer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newSharedJsonMessageConsumer

/**
 * An ordered consumer of [serde]'s values on [topics], named for [instanceInfo] (`<group>.consumer.<node>`) and subscribed as its group, reading each message as strict JSON.
 * See `newJsonMessageConsumer` for decoding, skipping and retrying.
 */
fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: JsonSerde.SchemaAware<VALUE>, topics: Set<Topic>, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<String>.() -> StreamConsumerBuilder<String> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return newJsonMessageConsumer(topics = topics, consumerName = instanceInfo.consumerName(), subscriptionName = instanceInfo.groupName, read = serde::deserialize, options = options, customize = customize)
}

fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: JsonSerde.SchemaAware<VALUE>, topic: Topic, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<String>.() -> StreamConsumerBuilder<String> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> = newMessageConsumer(serde, setOf(topic), instanceInfo, options, customize)

/** A shared consumer of [serde]'s values on [topics]: unordered, each message acknowledged on its own. Named and subscribed as [newMessageConsumer] is. */
fun <VALUE : Any> PulsarClient.newSharedMessageConsumer(serde: JsonSerde.SchemaAware<VALUE>, topics: Set<Topic>, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: QueueConsumerBuilder<String>.() -> QueueConsumerBuilder<String> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return newSharedJsonMessageConsumer(topics = topics, consumerName = instanceInfo.consumerName(), subscriptionName = instanceInfo.groupName, read = serde::deserialize, options = options, customize = customize)
}

fun <VALUE : Any> PulsarClient.newMessageProducer(serde: JsonSerde.SchemaAware<VALUE>, topic: Topic, name: Name, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> = newMessageProducer(name, topic, serde.asPulsarSchema(), customize)

fun <VALUE : Any> PulsarClient.newMessageProducer(serde: JsonSerde.SchemaAware<VALUE>, topic: Topic, instanceInfo: InstanceInfo, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> = newMessageProducer(serde, topic, Name("${instanceInfo.groupName.value}.producer.${instanceInfo.nodeName.value}"), customize)

private fun InstanceInfo.consumerName() = Name("${groupName.value}.consumer.${nodeName.value}")
