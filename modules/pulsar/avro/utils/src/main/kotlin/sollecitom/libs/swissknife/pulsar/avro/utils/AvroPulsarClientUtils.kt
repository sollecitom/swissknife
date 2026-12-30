package sollecitom.libs.swissknife.pulsar.avro.utils

import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.api.v5.schema.GenericRecord
import sollecitom.libs.swissknife.avro.serialization.utils.AvroSerde
import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.avro.serialization.asPulsarSchema
import sollecitom.libs.swissknife.pulsar.avro.serialization.valueResolution
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarStreamConsumerOptions
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultConsumerCustomization
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultProducerCustomization
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newAvroMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newMessageProducer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newSharedAvroMessageConsumer

/**
 * An ordered consumer of [serde]'s values on [topics], named for [instanceInfo] (`<group>.consumer.<node>`) and subscribed as its group. Each message is read with its writer's
 * schema resolved against the serde's. See `newAvroMessageConsumer` for decoding, skipping and retrying.
 */
fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: AvroSerde<VALUE>, topics: Set<Topic>, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<GenericRecord>.() -> StreamConsumerBuilder<GenericRecord> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    val resolution = serde.valueResolution()
    return newAvroMessageConsumer(topics = topics, consumerName = instanceInfo.consumerName(), subscriptionName = instanceInfo.groupName, read = resolution::read, options = options, customize = customize)
}

fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: AvroSerde<VALUE>, topic: Topic, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<GenericRecord>.() -> StreamConsumerBuilder<GenericRecord> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> = newMessageConsumer(serde, setOf(topic), instanceInfo, options, customize)

/** A shared consumer of [serde]'s values on [topics]: unordered, each message acknowledged on its own. Named and subscribed as [newMessageConsumer] is. */
fun <VALUE : Any> PulsarClient.newSharedMessageConsumer(serde: AvroSerde<VALUE>, topics: Set<Topic>, instanceInfo: InstanceInfo, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: QueueConsumerBuilder<GenericRecord>.() -> QueueConsumerBuilder<GenericRecord> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    val resolution = serde.valueResolution()
    return newSharedAvroMessageConsumer(topics = topics, consumerName = instanceInfo.consumerName(), subscriptionName = instanceInfo.groupName, read = resolution::read, options = options, customize = customize)
}

fun <VALUE : Any> PulsarClient.newMessageProducer(serde: AvroSerde<VALUE>, topic: Topic, name: Name, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> = newMessageProducer(name, topic, serde.asPulsarSchema(), customize)

fun <VALUE : Any> PulsarClient.newMessageProducer(serde: AvroSerde<VALUE>, topic: Topic, instanceInfo: InstanceInfo, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> = newMessageProducer(serde, topic, Name("${instanceInfo.groupName.value}.producer.${instanceInfo.nodeName.value}"), customize)

private fun InstanceInfo.consumerName() = Name("${groupName.value}.consumer.${nodeName.value}")
