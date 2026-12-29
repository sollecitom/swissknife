package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.prop
import kotlinx.coroutines.runBlocking
import org.apache.avro.util.RandomData
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.config.SubscriptionInitialPosition
import org.apache.pulsar.client.api.v5.schema.GenericRecord
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.AvroDecodeStack.Companion.encoded
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.AvroDecodeStack.Companion.schemaResource
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import java.time.Duration
import java.util.UUID
import org.apache.avro.Schema as AvroSchema
import org.apache.avro.generic.GenericData as AvroData

/* Each skip row on a real broker: a raw producer writes the bytes under the topic's schema, and a v5 consumer receives them as `autoConsume()` or `string()` would. */
@TestInstance(PER_CLASS)
class PulsarDecodingBrokerTests {

    private val pulsar = newPulsarContainer().apply { start() }
    private val admin = pulsar.admin()
    private val client = PulsarClient.builder().serviceUrl(pulsar.pulsarBrokerUrl).build()
    private val event = schemaResource("event.avsc")
    private val singleEnum = AvroSchema.Parser().parse("""{"type":"record","name":"Paint","namespace":"sollecitom.decoding.test","fields":[{"name":"colour","type":{"type":"enum","name":"Colour","symbols":["RED"]}}]}""")

    @Test
    fun `a valid record decodes`() {

        val record = AvroData.Record(singleEnum).apply { put("colour", AvroData.EnumSymbol(singleEnum.getField("colour").schema(), "RED")) }

        val decoding = decodingAvro(singleEnum, record.encoded())

        assertThat(decoding).isInstanceOf<PulsarDecoding.Decoded<*>>()
    }

    @Test
    fun `a message with no schema version has no writer schema (row 1)`() {

        val topic = newScalableTopic()
        client.newProducer(Schema.bytes()).topic(topic).create().use { producer -> producer.newMessage().value(byteArrayOf(1, 2, 3)).send() }

        val decoding = receiving(topic, Schema.autoConsume()) { runBlocking { PulsarMessageDecoding.avro(it) } }

        assertThat(decoding).isUndecodableAs(DecodeRow.NO_WRITER_SCHEMA)
    }

    @Test
    fun `a message whose writer schema was deleted has no writer schema (row 1)`() {

        val topic = newScalableTopic()
        val raw = RawSchema(SchemaInfo.of(event.fullName, SchemaType.AVRO, event.toString().encodeToByteArray(), emptyMap()))
        val valid = (RandomData(event, 1, 1L).first() as org.apache.avro.generic.GenericRecord).encoded()
        client.newProducer(raw).topic(topic).create().use { producer -> producer.newMessage().value(valid).send() }
        admin.schemas().deleteSchema(topic, true)

        val decoding = receiving(topic, Schema.autoConsume()) { runBlocking { PulsarMessageDecoding.avro(it) } }

        assertThat(decoding).isUndecodableAs(DecodeRow.NO_WRITER_SCHEMA)
    }

    @Test
    fun `a message with no value (row 2)`() {

        assertThat(decodingAvro(event, value = null)).isUndecodableAs(DecodeRow.NULL_VALUE)
    }

    @Test
    fun `truncated bytes (row 3)`() {

        assertThat(decodingAvro(event, byteArrayOf(0x02, 0x61))).isUndecodableAs(DecodeRow.TRUNCATED)
    }

    @Test
    fun `a number encoded longer than its type allows (row 4)`() {

        assertThat(decodingAvro(event, ByteArray(11) { 0xff.toByte() })).isUndecodableAs(DecodeRow.BAD_VARINT)
    }

    @Test
    fun `a union index out of range (row 5)`() {

        assertThat(decodingAvro(event, byteArrayOf(0x02, 0x61, 0x02, 0x0a))).isUndecodableAs(DecodeRow.INDEX_OUT_OF_RANGE)
    }

    @Test
    fun `an enum index out of range (row 5)`() {

        assertThat(decodingAvro(singleEnum, byteArrayOf(0x0a))).isUndecodableAs(DecodeRow.INDEX_OUT_OF_RANGE)
    }

    @Test
    fun `a negative string length (row 6)`() {

        assertThat(decodingAvro(event, byteArrayOf(0x09))).isUndecodableAs(DecodeRow.MALFORMED_DATA)
    }

    @Test
    fun `a string length of two to the thirty-second (row 9)`() {

        assertThat(decodingAvro(event, byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x20))).isUndecodableAs(DecodeRow.BEYOND_ANY_JVM)
    }

    @Test
    fun `JSON bytes that aren't UTF-8 (row J1)`() {

        assertThat(decodingJson(byteArrayOf(0x7b, 0x22, 0x61, 0x22, 0x3a, 0x22, 0xc3.toByte(), 0x28, 0x22, 0x7d))).isUndecodableAs(DecodeRow.NOT_UTF8)
    }

    @Test
    fun `bytes that aren't JSON (row J2)`() {

        assertThat(decodingJson("not json".encodeToByteArray())).isUndecodableAs(DecodeRow.NOT_JSON)
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun decodingAvro(writerSchema: AvroSchema, value: ByteArray?): PulsarDecoding<*> {

        val topic = newScalableTopic()
        val raw = RawSchema(SchemaInfo.of(writerSchema.fullName, SchemaType.AVRO, writerSchema.toString().encodeToByteArray(), emptyMap()))
        client.newProducer(raw).topic(topic).create().use { producer -> producer.newMessage().value(value).send() }
        return receiving(topic, Schema.autoConsume()) { runBlocking { PulsarMessageDecoding.avro(it) } }
    }

    private fun decodingJson(value: ByteArray): PulsarDecoding<*> {

        val topic = newScalableTopic()
        client.newProducer(RawSchema(SchemaInfo.of("String", SchemaType.STRING, ByteArray(0), emptyMap()))).topic(topic).create().use { producer -> producer.newMessage().value(value).send() }
        return receiving(topic, Schema.string()) { PulsarMessageDecoding.json(it) }
    }

    private fun <VALUE, RESULT> receiving(topic: String, schema: Schema<VALUE>, decode: (Message<VALUE>) -> RESULT): RESULT {

        val consumer = client.newStreamConsumer(schema).topic(topic).subscriptionName(UUID.randomUUID().toString()).subscriptionInitialPosition(SubscriptionInitialPosition.EARLIEST).subscribe()
        return consumer.use { decode(it.receive(Duration.ofSeconds(30)) ?: error("No message arrived on $topic")) }
    }

    private fun newScalableTopic(): String = "topic://public/default/${UUID.randomUUID().toString()}".also { admin.scalableTopics().createScalableTopic(it, 1) }

    private fun assertk.Assert<PulsarDecoding<*>>.isUndecodableAs(row: DecodeRow) = isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(row)

    /* Writes its bytes as they are, under whatever schema it declares, as another producer with corrupt bytes would. */
    private class RawSchema(private val info: SchemaInfo) : Schema<ByteArray> {
        override fun encode(message: ByteArray) = message
        override fun decode(bytes: ByteArray) = bytes
        override fun schemaInfo() = info
    }
}
