package sollecitom.libs.swissknife.pulsar.messaing.test.utils.json

import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.json.utils.newMessageConsumer
import sollecitom.libs.swissknife.pulsar.json.utils.newMessageProducer
import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer

context(randomGenerator: RandomGenerator)
fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: JsonSerde.SchemaAware<VALUE>, topic: Topic, groupName: Name = Name.random(), nodeName: Name = Name.random(), customize: StreamConsumerBuilder<String>.() -> StreamConsumerBuilder<String> = { this }): ReadinessAwareMessageConsumer<VALUE> = newMessageConsumer(serde, setOf(topic), groupName, nodeName, customize)

context(randomGenerator: RandomGenerator)
fun <VALUE : Any> PulsarClient.newMessageConsumer(serde: JsonSerde.SchemaAware<VALUE>, topics: Set<Topic>, groupName: Name = Name.random(), nodeName: Name = Name.random(), customize: StreamConsumerBuilder<String>.() -> StreamConsumerBuilder<String> = { this }): ReadinessAwareMessageConsumer<VALUE> = newMessageConsumer(serde = serde, topics = topics, instanceInfo = InstanceInfo(nodeName = nodeName, groupName = groupName), customize = customize)

context(randomGenerator: RandomGenerator)
fun <VALUE : Any> PulsarClient.newMessageProducer(serde: JsonSerde.SchemaAware<VALUE>, topic: Topic, groupName: Name = Name.random(), nodeName: Name = Name.random(), customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { this }): MessageProducer<VALUE> = newMessageProducer(serde = serde, topic = topic, instanceInfo = InstanceInfo(nodeName = nodeName, groupName = groupName), customize = customize)