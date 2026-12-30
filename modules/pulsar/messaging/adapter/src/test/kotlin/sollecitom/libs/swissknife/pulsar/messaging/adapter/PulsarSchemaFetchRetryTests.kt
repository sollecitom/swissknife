package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.any
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.apache.avro.SchemaBuilder
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericDatumWriter
import org.apache.avro.io.EncoderFactory
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.dispatching
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.io.ByteArrayOutputStream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * A decode that must be retried decodes the same received message again, so a retry only helps if Pulsar doesn't remember the failure. The writer schema is fetched when a
 * message is first decoded; pausing the broker once the message is in the consumer's receive queue makes that fetch time out (row 13), and once the broker is back the same
 * message decodes. Its own broker, since it's paused. It waits on what the broker and the consumer report, never on fixed delays.
 */
@TestInstance(PER_CLASS)
class PulsarSchemaFetchRetryTests : Generators by Generators.from() {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client(settings = mapOf("pulsar.operation.timeout" to "2s"))
    private val admin = pulsar.admin()

    @Test
    fun `a message whose writer schema couldn't be fetched decodes once the broker is back`() = test(timeout = 180.seconds) {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, isAllowAutoUpdateSchema = true) }
        val subscription = Name.random()
        val consumer = client.newAvroMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { bytes, writerSchema -> writerSchema.name to bytes.size }, options = PulsarStreamConsumerOptions(decodeRetry = DecodeRetry(initialDelay = 200.milliseconds, maximumDelay = 1.seconds)))
        consumer.start()
        admin.dispatching(topic, subscription) { produceAvro(topic) }

        pause()
        val receiving = async { consumer.receive() }
        val whilePaused = withTimeout(60.seconds) {
            while (consumer.healthDetail.none { it.contains("retrying the decode") }) delay(100.milliseconds)
            consumer.healthDetail
        }
        unpause()
        val received = withTimeout(90.seconds) { receiving.await() }
        consumer.stop()

        assertThat(whilePaused).any { it.contains("retrying the decode") }
        assertThat(received.value.first).isEqualTo("Paint")
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun pause() {
        pulsar.dockerClient.pauseContainerCmd(pulsar.containerId).exec()
    }

    private fun unpause() {
        pulsar.dockerClient.unpauseContainerCmd(pulsar.containerId).exec()
    }

    private fun produceAvro(topic: Topic) {

        val schema = SchemaBuilder.record("Paint").namespace("sollecitom.consumer.test").fields().requiredString("colour").endRecord()
        val raw = RawSchema(SchemaInfo.of(schema.fullName, SchemaType.AVRO, schema.toString().encodeToByteArray(), emptyMap()))
        val record = ByteArrayOutputStream().also { out -> EncoderFactory.get().binaryEncoder(out, null).also { GenericDatumWriter<Any>(schema).write(GenericData.Record(schema).apply { put("colour", "red") }, it); it.flush() } }.toByteArray()
        client.newProducer(raw).topic(topic.fullName.value).create().use { it.newMessage().value(record).send() }
    }

    /* Writes its bytes as they are, under the schema it declares. */
    private class RawSchema(private val info: SchemaInfo) : Schema<ByteArray> {
        override fun encode(message: ByteArray) = message
        override fun decode(bytes: ByteArray) = bytes
        override fun schemaInfo() = info
    }
}
