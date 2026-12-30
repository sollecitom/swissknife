package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeout
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.testcontainers.pulsar.PulsarContainer
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.test.utils.PulsarTestBrokerSettings
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test


/* The broker stamps entries on scalable topics, per segment, and the client never makes them up: a broker that doesn't stamp gives no log entry. */
@TestInstance(PER_CLASS)
class PulsarLogEntryTests : Generators by Generators.from() {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client()

    @Test
    fun `received messages carry the broker's index and append time, in their segment's log`() = test {

        val (first, second) = pulsar.twoReceivedMessages(client)

        assertThat(first.logEntry).isNotNull().transform { it.log.value.startsWith("segment://") }.isTrue()
        assertThat(second.logEntry).isNotNull().transform { it.index }.isEqualTo(first.logEntry?.index?.plus(1))
        assertThat(first.logEntry).isNotNull().transform { it.appendedAt }.isNotNull()
    }

    @Test
    fun `a received message has no log entry when the broker doesn't stamp entries`() = test {

        val unstamped = newPulsarContainer(brokerSettings = PulsarTestBrokerSettings.withoutBrokerEntryMetadata).apply { start() }
        try {
            unstamped.client().use { unstampedClient ->
                val (first, _) = unstamped.twoReceivedMessages(unstampedClient)

                assertThat(first.logEntry).isNull()
            }
        } finally {
            unstamped.stop()
        }
    }

    // The broker's limit (17 MiB) leaves room for a value of L (16 MiB) and its metadata, so it travels as one entry: the index advances by one around it.
    @Test
    fun `a value of exactly the message size limit arrives as one entry`() = test(timeout = 120.seconds) {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random()))
        pulsar.admin().use { it.ensureTopicExists(topic, isAllowAutoUpdateSchema = true) }
        val producer = client.newMessageProducer(Name.random(), topic, Schema.bytes())
        val consumer = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), schema = Schema.bytes())
        consumer.start()
        val value = Random.nextBytes(SIXTEEN_MIB)
        producer.produce(outboundMessage(key = "key", value = byteArrayOf(1)))
        producer.produce(outboundMessage(key = "key", value = value))
        producer.produce(outboundMessage(key = "key", value = byteArrayOf(2)))

        val (before, limit, after) = List(3) { withTimeout(60.seconds) { consumer.receive() } }
        producer.stop()
        consumer.stop()

        assertThat(limit.value.contentEquals(value)).isTrue()
        assertThat(limit.logEntry?.index).isEqualTo(before.logEntry?.index?.plus(1))
        assertThat(after.logEntry?.index).isEqualTo(limit.logEntry?.index?.plus(1))
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        pulsar.stop()
    }

    private companion object {
        const val SIXTEEN_MIB = 16 * 1024 * 1024
    }

    private suspend fun PulsarContainer.twoReceivedMessages(client: PulsarClient): Pair<ReceivedMessage<String>, ReceivedMessage<String>> {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random()))
        admin().use { it.ensureTopicExists(topic, isAllowAutoUpdateSchema = true) }
        val producer = client.newMessageProducer(Name.random(), topic, Schema.string())
        val consumer = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), schema = Schema.string())
        consumer.start()
        producer.produce(outboundMessage(key = "key", value = "first"))
        producer.produce(outboundMessage(key = "key", value = "second"))
        val first = consumer.receive()
        val second = consumer.receive()
        producer.stop()
        consumer.stop()
        return first to second
    }
}
