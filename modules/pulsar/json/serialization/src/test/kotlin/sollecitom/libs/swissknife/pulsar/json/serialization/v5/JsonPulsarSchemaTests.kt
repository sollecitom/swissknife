package sollecitom.libs.swissknife.pulsar.json.serialization.v5

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.apache.pulsar.client.api.SchemaSerializationException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.apache.pulsar.client.api.v5.schema.Schema as PulsarSchema

@TestInstance(PER_CLASS)
class JsonPulsarSchemaTests {

    @Test
    fun `a value is written as its JSON in UTF-8 and read back`() {

        val schema = TextSerde(text = { JSONObject().put("name", it).toString() }).asPulsarSchema()

        val bytes = schema.encode("Bruce")

        assertThat(bytes.decodeToString()).isEqualTo("""{"name":"Bruce"}""")
        assertThat(schema.decode(bytes)).isEqualTo("Bruce")
    }

    @Test
    fun `it declares what Pulsar's own string schema declares`() {

        val declared = TextSerde(text = { "{}" }).asPulsarSchema().schemaInfo()
        val pulsars = PulsarSchema.string().schemaInfo()

        assertThat(declared.name()).isEqualTo(pulsars.name())
        assertThat(declared.type()).isEqualTo(pulsars.type())
        assertThat(declared.schema().toList()).isEqualTo(pulsars.schema().toList())
        assertThat(declared.properties()).isEqualTo(pulsars.properties())
    }

    @Test
    fun `JSON our consumers wouldn't hand over is refused before it's sent, one case per kind`() {

        val refusedTexts = listOf(
            """{"name":"a","name":"b"}""",
            """{"name":"${"\\"}ud800"}""",
            """["not","an","object"]""",
            """{"deep":${"[".repeat(600)}${"]".repeat(600)}}""",
        )

        refusedTexts.forEach { text ->

            val result = catchingFailures { TextSerde(text = { text }).asPulsarSchema().encode("ignored") }

            assertThat(result).isFailure().isInstanceOf<SchemaSerializationException>()
        }
    }

    @Test
    fun `a lone surrogate is refused, never sent with a replacement character`() {

        val schema = ObjectSerde(json = { JSONObject().put("s", "a\uD800b") }).asPulsarSchema()

        val result = catchingFailures { schema.encode("ignored") }

        assertThat(result).isFailure().isInstanceOf<SchemaSerializationException>()
    }

    /* A serde whose JSON object is whatever [json] builds. */
    private class ObjectSerde(private val json: () -> JSONObject) : JsonSerde.SchemaAware<String> {

        override val schema: JsonSchema get() = throw UnsupportedOperationException("not needed")

        override fun serialize(value: String): JSONObject = json()

        override fun deserialize(value: JSONObject): String = value.getString("s")
    }

    /* A serde whose JSON is whatever [text] writes, so a test can make it write JSON that's off. */
    private class TextSerde(private val text: (String) -> String) : JsonSerde.SchemaAware<String> {

        override val schema: JsonSchema get() = throw UnsupportedOperationException("not needed")

        override fun serialize(value: String): JSONObject = RawJsonObject(text(value))

        override fun deserialize(value: JSONObject): String = value.getString("name")
    }

    /* A JSONObject whose text is fixed, as a serde with a bug could produce. */
    private class RawJsonObject(private val text: String) : JSONObject() {
        override fun toString() = text
    }
}
