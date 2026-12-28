package sollecitom.libs.swissknife.pulsar.json.serialization

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.apache.pulsar.client.api.SchemaSerializationException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.asSchema
import sollecitom.libs.swissknife.json.parsing.parse
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class JsonPulsarSchemaTests {

    private val schema = NameSerde.asPulsarSchema()

    @Test
    fun `decoding a message`() {

        val bytes = schema.encode("Bruce")

        val decoded = schema.decode(bytes)

        assertThat(decoded).isEqualTo("Bruce")
    }

    @Test
    fun `attempting to decode a message with content after its JSON object`() {

        val bytes = """{"name":"Bruce"} trailing""".encodeToByteArray()

        val attempt = runCatching { schema.decode(bytes) }

        assertThat(attempt).failedThrowing<SchemaSerializationException>()
    }

    @Test
    fun `attempting to decode a message that isn't UTF-8`() {

        val bytes = "{\"name\":\"Bru".encodeToByteArray() + byteArrayOf(0xC3.toByte()) + "\"}".encodeToByteArray()

        val attempt = runCatching { schema.decode(bytes) }

        assertThat(attempt).failedThrowing<SchemaSerializationException>()
    }

    private object NameSerde : JsonSerde.SchemaAware<String> {

        override val schema: JsonSchema = JSONObject.parse("""{"type":"object","required":["name"],"properties":{"name":{"type":"string"}}}""").asSchema()

        override fun serialize(value: String) = JSONObject().put("name", value)

        override fun deserialize(value: JSONObject): String = value.getString("name")
    }
}
