package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import kotlinx.coroutines.runBlocking
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.MessagingTestSpecification
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.pulsar.utils.newClient
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.seconds

/* The messaging specification every adapter runs, on scalable topics, through the ordered consumer. */
@TestInstance(PER_CLASS)
class PulsarMessagingTests : MessagingTestSpecification, Generators by Generators.from() {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client()
    private val admin = pulsar.admin()

    override fun newTopic(tenant: Name, namespaceName: Name, namespace: Topic.Namespace, name: Name, kind: Topic.Kind): Topic = Topic.of(kind, namespace, name).also { admin.ensureTopicExists(it, isAllowAutoUpdateSchema = true) }

    override fun newMessageProducer(topic: Topic, name: String): MessageProducer<String> = client.newMessageProducer(Name(name), topic, Schema.string())

    override fun newMessageConsumer(topics: Set<Topic>, subscriptionName: String, name: String): MessageConsumer<String> = client.newMessageConsumer(topics, consumerName = Name(name), subscriptionName = Name(subscriptionName), schema = Schema.string()).also { runBlocking { it.start() } }

    @Test
    fun `a consumer's name and subscription name are there before it starts`() {

        val consumer = client.newMessageConsumer(setOf(newTopic()), consumerName = Name("group.consumer.node"), subscriptionName = Name("group"), schema = Schema.string())

        assertThat(consumer.name).isEqualTo(Name("group.consumer.node"))
        assertThat(consumer.subscriptionName).isEqualTo(Name("group"))
    }

    @Test
    fun `stopping a consumer or producer that never started does not connect`() = test(timeout = 10.seconds) {

        val configuration = PulsarClientConfiguration(root = "pulsar")
        val unreachable = configuration.newClient(Environment.from(configuration.brokerUrl.name to "pulsar://localhost:1"))
        val topic = Topic.scalable(Name.random())
        val consumer = unreachable.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), schema = Schema.string())
        val producer = unreachable.newMessageProducer(Name.random(), topic, Schema.string())

        val result = suspendCatchingFailures {
            consumer.stop()
            producer.stop()
        }

        assertThat(result).isSuccess()
        unreachable.close()
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }
}
