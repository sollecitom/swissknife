package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import org.apache.pulsar.client.api.Schema
import org.apache.pulsar.client.api.SubscriptionInitialPosition
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.pulsar.test.utils.withBrokerEnv
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.test.utils.execution.utils.test

@TestInstance(PER_CLASS)
class PulsarLogEntryTests : Generators by Generators.from() {

    private val pulsar = newPulsarContainer().withBrokerEnv(brokerEntryStamping).apply { start() }
    private val client = pulsar.client()
    private val admin = pulsar.admin()

    @Test
    fun `received messages carry the broker's index and append time, in their partition's log`() = test {

        val topic = Topic.persistent(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, isAllowAutoUpdateSchema = true) }
        val producer = client.newMessageProducer(Name.random(), topic, Schema.STRING)
        val consumer = client.newMessageConsumer(topic) { client.newConsumer(Schema.STRING).topics(it).subscriptionName(Name.random().value).subscriptionInitialPosition(SubscriptionInitialPosition.Earliest) }
        consumer.start()

        producer.produce(outboundMessage(key = "key", value = "first"))
        producer.produce(outboundMessage(key = "key", value = "second"))
        val first = consumer.receive().logEntry
        val second = consumer.receive().logEntry
        producer.stop()
        consumer.stop()

        assertThat(first).isNotNull().transform { it.log }.isEqualTo(Name("${topic.fullName.value}-partition-0"))
        assertThat(second).isNotNull().transform { it.index }.isEqualTo(first?.index?.plus(1))
        assertThat(first).isNotNull().transform { it.appendedAt }.isNotNull()
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private companion object {
        val brokerEntryStamping = mapOf(
            "brokerEntryMetadataInterceptors" to "org.apache.pulsar.common.intercept.AppendIndexMetadataInterceptor,org.apache.pulsar.common.intercept.AppendBrokerTimestampMetadataInterceptor",
            "exposingBrokerEntryMetadataToClientEnabled" to "true"
        )
    }
}
