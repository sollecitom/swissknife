package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.TopicPartition
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import kotlin.random.Random
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import kotlinx.coroutines.runBlocking
import org.apache.pulsar.client.api.PulsarClient
import org.apache.pulsar.client.api.Schema
import org.apache.pulsar.client.api.SubscriptionInitialPosition
import org.apache.pulsar.client.api.SubscriptionType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.MessagingTestSpecification
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.pulsar.utils.configureNamespace
import sollecitom.libs.swissknife.pulsar.utils.createNamespace
import sollecitom.libs.swissknife.pulsar.utils.createTenant
import sollecitom.libs.swissknife.pulsar.utils.ensureTopicExists
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarMessagingTests : MessagingTestSpecification, Generators by Generators.from() {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client()
    private val admin = pulsar.admin()

    override fun newTopic(tenant: Name, namespaceName: Name, namespace: Topic.Namespace, name: Name, persistent: Boolean): Topic = Topic.of(persistent, namespace, name).also { admin.ensureTopicExists(it, isAllowAutoUpdateSchema = true) }

    override fun newMessageProducer(topic: Topic, name: String): MessageProducer<String> = client.newMessageProducer(Name(name), topic, Schema.STRING)

    override fun newMessageConsumer(topics: Set<Topic>, subscriptionName: String, name: String): MessageConsumer<String> = client.newMessageConsumer(topics) {
        client.newConsumer(Schema.STRING).topics(it).subscriptionName(subscriptionName).consumerName(name).subscriptionInitialPosition(SubscriptionInitialPosition.Earliest)
    }.also { runBlocking { it.start() } }

    @Test
    fun `a plain consumer keeps the configured subscription type`() = test {

        val topic = newTopic()
        val subscriptionName = Name.random().value
        val consumer = client.newMessageConsumer(topic) { client.newConsumer(Schema.STRING).topics(it).subscriptionName(subscriptionName).subscriptionType(SubscriptionType.Shared) }

        consumer.start()
        val subscriptionType = admin.topics().getPartitionedStats(topic.fullName.value, false).subscriptions.getValue(subscriptionName).type
        consumer.stop()

        assertThat(subscriptionType).isEqualTo(SubscriptionType.Shared.name)
    }

    @Test
    fun `a partition-assignment-aware consumer forces a failover subscription`() = test {

        val topic = newTopic()
        val subscriptionName = Name.random().value
        val consumer = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic)) { client.newConsumer(Schema.STRING).topics(it).subscriptionName(subscriptionName).subscriptionType(SubscriptionType.Shared) }

        consumer.start()
        val subscriptionType = admin.topics().getPartitionedStats(topic.fullName.value, false).subscriptions.getValue(subscriptionName).type
        consumer.stop()

        assertThat(subscriptionType).isEqualTo(SubscriptionType.Failover.name)
    }

    @Test
    fun `a partition-aware consumer reports each partition it is assigned, with its topic`() = test {

        val topic = newTopic()
        val consumer = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic)) { client.newConsumer(Schema.STRING).topics(it).subscriptionName(Name.random().value).consumerName("assigned-consumer") }
        val firstChange = async(start = CoroutineStart.UNDISPATCHED) { consumer.partitionAssignmentChanges.first() }

        consumer.start()
        val change = firstChange.await()
        consumer.stop()

        assertThat(change).isEqualTo(PartitionAssigned(TopicPartition(topic, Topic.Partition.of(0)), "assigned-consumer"))
    }

    @Test
    fun `a received message has no log entry when the broker doesn't stamp entries`() = test {

        val topic = newTopic()
        val producer = newMessageProducer(topic)
        val consumer = newMessageConsumer(setOf(topic))

        producer.produce(outboundMessage(key = "key", value = "value"))
        val received = consumer.receive()
        producer.stop()
        consumer.stop()

        assertThat(received.logEntry).isNull()
    }

    @Test
    fun `producing after the producer stopped is refused as a closed producer, not published`() = test {

        val topic = newTopic()
        val producer = newMessageProducer(topic)
        producer.produce(outboundMessage(key = "key", value = "first"))
        producer.stop()

        val result = catchingFailures { runBlocking { producer.produce(outboundMessage(key = "key", value = "second")) } }

        assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
            transform { it.problem }.isEqualTo(Problem.Refused.ProducerClosed)
            transform { it.effect }.isEqualTo(Effect.NotPublished)
        }
    }

    @Test
    fun `producing to a topic that doesn't exist is refused as a missing topic, not published`() = test {

        val tenant = Name.random()
        val namespace = Name.random()
        admin.createTenant(tenant.value)
        admin.createNamespace(tenant.value, namespace.value)
        admin.configureNamespace(tenant.value, namespace.value, allowTopicCreation = false)
        val missing = Topic.persistent(Name.random(), Topic.Namespace(tenant, namespace))
        val producer = newMessageProducer(missing)

        val result = catchingFailures { runBlocking { producer.produce(outboundMessage(key = "key", value = "value")) } }
        producer.stop()

        assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
            transform { it.problem }.isEqualTo(Problem.Refused.MissingTopic)
            transform { it.effect }.isEqualTo(Effect.NotPublished)
        }
    }

    @Test
    fun `producing a value above the broker's message size is refused as too large, not published`() = test {

        val topic = newTopic()
        val producer = client.newMessageProducer(Name.random(), topic, Schema.BYTES) { enableBatching(false).enableChunking(false) }
        val incompressible = Random.nextBytes(6 * 1024 * 1024)

        val result = catchingFailures { runBlocking { producer.produce(outboundMessage(key = "key", value = incompressible)) } }
        producer.stop()

        assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
            transform { it.problem }.isEqualTo(Problem.Refused.TooLarge)
            transform { it.effect }.isEqualTo(Effect.NotPublished)
        }
    }

    @Test
    fun `stopping a consumer or producer that never started does not connect`() = test(timeout = 10.seconds) {

        val unreachable = PulsarClient.builder().serviceUrl("pulsar://localhost:1").build()
        val topic = Topic.persistent(Name.random())
        val consumer = unreachable.newMessageConsumer(topic) { unreachable.newConsumer(Schema.STRING).topics(it).subscriptionName("never") }
        val producer = unreachable.newMessageProducer(Name.random(), topic, Schema.STRING)

        val result = runCatching {
            consumer.stop()
            producer.stop()
        }

        assertThat(result).isSuccess()
        unreachable.close()
    }

    @Test
    fun `auto-created topics are partitioned`() {

        val tenant = Name.random().value
        val namespace = Name.random().value
        admin.createTenant(tenant)
        admin.createNamespace(tenant, namespace)

        admin.configureNamespace(tenant, namespace, allowTopicCreation = true)
        val autoTopicCreation = admin.namespaces().getAutoTopicCreation("$tenant/$namespace")

        assertThat(autoTopicCreation.topicType).isEqualTo("partitioned")
        assertThat(autoTopicCreation.defaultNumPartitions).isEqualTo(1)
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }
}
