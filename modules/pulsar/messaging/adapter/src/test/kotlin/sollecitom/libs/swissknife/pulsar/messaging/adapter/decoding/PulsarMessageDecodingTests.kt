package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import kotlinx.coroutines.runBlocking
import org.apache.avro.generic.GenericData
import org.apache.pulsar.client.api.SchemaSerializationException
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.MessageId
import org.apache.pulsar.client.api.v5.schema.Field
import org.apache.pulsar.client.api.v5.schema.GenericRecord
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.io.EOFException
import java.time.Instant
import java.util.Optional

@TestInstance(PER_CLASS)
class PulsarMessageDecodingTests {

    private val schema = org.apache.avro.Schema.Parser().parse("""{"type":"record","name":"Thing","fields":[{"name":"name","type":"string"}]}""")

    @Test
    fun `an Avro value decodes to the writer's record`() {

        val record = GenericData.Record(schema).apply { put("name", "first") }

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { StubRecord(SchemaType.AVRO, record) })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Decoded<*>>().prop(PulsarDecoding.Decoded<*>::raw).isSameInstanceAs(record)
    }

    @Test
    fun `a value that arrived as bytes, for want of a writer schema, is undecodable`() {

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { StubRecord(SchemaType.BYTES, byteArrayOf(1, 2)) })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.NO_WRITER_SCHEMA)
    }

    @Test
    fun `a message with no value is undecodable`() {

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { null })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.NULL_VALUE)
    }

    @Test
    fun `a value of another schema type is unmatched, so it's retried loudly`() {

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { StubRecord(SchemaType.JSON, "{}") })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `what decoding throws goes through the classifier`() {

        val corrupt = SchemaSerializationException(EOFException().apply { stackTrace = arrayOf(StackTraceElement("org.apache.avro.io.BinaryDecoder", "readInt", "BinaryDecoder.java", 147)) })

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { throw corrupt })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.TRUNCATED)
    }

    @Test
    fun `a failure reading the value's schema type goes through the classifier too`() {

        val corrupt = SchemaSerializationException(EOFException().apply { stackTrace = arrayOf(StackTraceElement("org.apache.avro.io.BinaryDecoder", "readInt", "BinaryDecoder.java", 147)) })
        val lazilyDecoded = object : GenericRecord by StubRecord(SchemaType.AVRO, Any()) {
            override fun schemaType(): SchemaType = throw corrupt
        }

        val decoding = runBlocking { PulsarMessageDecoding.avro(StubMessage(value = { lazilyDecoded })) }

        assertThat(decoding).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.TRUNCATED)
    }

    @Test
    fun `a JSON message that fails outside the parser is unmatched`() {

        val failing = object : Message<String> by StubMessage(value = { "" }) {
            override fun data(): ByteArray = throw IllegalStateException("the payload can't be read")
        }

        assertThat(PulsarMessageDecoding.json(failing)).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `a JSON object decodes from the bytes, never from the string value`() {

        val decoding = PulsarMessageDecoding.json(StubMessage<String>(value = { throw AssertionError("value() read") }, data = """{"name":"first"}""".encodeToByteArray()))

        assertThat(decoding).isInstanceOf<PulsarDecoding.Decoded<*>>().transform { (it.raw as JSONObject).getString("name") }.isEqualTo("first")
    }

    @Test
    fun `each JSON row has its outcome`() {

        val bytesAndOutcomes = listOf(
            byteArrayOf(0x7b, 0xc3.toByte(), 0x28, 0x7d) to Outcome.Skip(DecodeRow.NOT_UTF8),
            "not json".encodeToByteArray() to Outcome.Skip(DecodeRow.NOT_JSON),
            "${"[".repeat(600)}${"]".repeat(600)}".let { """{"a":$it}""" }.encodeToByteArray() to Outcome.Retry(DecodeRow.JSON_LIMIT),
            """{"a":1,"a":2}""".encodeToByteArray() to Outcome.Retry(DecodeRow.JSON_POLICY),
            """["a"]""".encodeToByteArray() to Outcome.Retry(DecodeRow.NOT_AN_OBJECT),
        )

        bytesAndOutcomes.forEach { (bytes, outcome) ->
            val decoding = PulsarMessageDecoding.json(StubMessage<String>(value = { String(bytes) }, data = bytes))
            when (outcome) {
                is Outcome.Skip -> assertThat(decoding).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(outcome.row)
                is Outcome.Retry -> assertThat(decoding).isInstanceOf<PulsarDecoding.Retry>().prop(PulsarDecoding.Retry::row).isEqualTo(outcome.row)
            }
        }
    }

    @Test
    fun `a JSON message with no value is undecodable as such, and an empty one as not JSON`() {

        assertThat(PulsarMessageDecoding.json(StubMessage<String>(value = { null }, data = ByteArray(0)))).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.NULL_VALUE)
        assertThat(PulsarMessageDecoding.json(StubMessage(value = { "" }, data = ByteArray(0)))).isInstanceOf<PulsarDecoding.Undecodable>().prop(PulsarDecoding.Undecodable::row).isEqualTo(DecodeRow.NOT_JSON)
    }

    private sealed interface Outcome {
        data class Skip(val row: DecodeRow) : Outcome
        data class Retry(val row: DecodeRow) : Outcome
    }

    private class StubRecord(private val type: SchemaType, private val native: Any) : GenericRecord {
        override fun schemaType() = type
        override fun nativeObject() = native
        override fun fields(): List<Field> = emptyList()
        override fun field(fieldName: String): Any? = null
    }

    private class StubMessage<T>(private val value: () -> T?, private val data: ByteArray = ByteArray(0)) : Message<T> {
        override fun value(): T? = value.invoke()
        override fun data() = data
        override fun id(): MessageId = throw UnsupportedOperationException()
        override fun key(): Optional<String> = Optional.empty()
        override fun properties(): Map<String, String> = emptyMap()
        override fun publishTime(): Instant = Instant.EPOCH
        override fun eventTime(): Optional<Instant> = Optional.empty()
        override fun sequenceId() = 0L
        override fun producerName(): Optional<String> = Optional.empty()
        override fun topic() = "topic://public/default/things"
        override fun redeliveryCount() = 0
        override fun size() = data.size
        override fun replicatedFrom(): Optional<String> = Optional.empty()
    }
}
