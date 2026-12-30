package sollecitom.libs.swissknife.http4k.utils

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.lens.LensFailure
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.nio.ByteBuffer
import sollecitom.libs.swissknife.http4k.utils.lens.jsonObject
import sollecitom.libs.swissknife.http4k.utils.lens.map
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.asSchema
import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class BodyLensExtensionsTests {

    private val lens = Body.jsonObject().map(NameSerde).toLens()

    @Test
    fun `a body matching the serde's schema is deserialized`() {

        val request = """{"name":"Bruce"}""".asJsonRequest()

        val name = lens(request)

        assertThat(name).isEqualTo("Bruce")
    }

    @Test
    fun `a body that doesn't match the serde's schema is a lens failure`() {

        val request = """{"name":""}""".asJsonRequest()

        val result = catchingFailures { lens(request) }

        assertThat(result).failedThrowing<LensFailure>()
    }

    @Test
    fun `a read-only lens also rejects a body that doesn't match the deserializer's schema`() {

        val readOnlyLens = Body.jsonObject().map(nameDeserializer).toLens()
        val request = """{"name":""}""".asJsonRequest()

        val result = catchingFailures { readOnlyLens(request) }

        assertThat(result).failedThrowing<LensFailure>()
    }

    @Test
    fun `attempting to read a body with content after its JSON object`() {

        val request = """{"name":"Bruce"} trailing""".asJsonRequest()

        val attempt = catchingFailures { lens(request) }

        assertThat(attempt).failedThrowing<LensFailure>()
    }

    @Test
    fun `attempting to read a body that isn't UTF-8`() {

        val bytes = "{\"name\":\"Bru".encodeToByteArray() + byteArrayOf(0xC3.toByte()) + "\"}".encodeToByteArray()
        val request = Request(Method.POST, "/names").header("Content-Type", ContentType.APPLICATION_JSON.value).body(Body(ByteBuffer.wrap(bytes)))

        val attempt = catchingFailures { lens(request) }

        assertThat(attempt).failedThrowing<LensFailure>()
    }

    @Test
    fun `reading a body nested as deeply as a configured depth`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8
        val lens = Body.jsonObject().map(AnyObjectSerde, maxNestingDepth = raisedDepth).toLens()
        val body = nestedObject(depth = raisedDepth).toString()

        val read = lens(body.asJsonRequest())

        assertThat(read.toString()).isEqualTo(body)
    }

    @Test
    fun `attempting to read a body nested deeper than a configured depth`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8
        val lens = Body.jsonObject().map(AnyObjectSerde, maxNestingDepth = raisedDepth).toLens()
        val request = nestedObject(depth = raisedDepth + 1).toString().asJsonRequest()

        val attempt = catchingFailures { lens(request) }

        assertThat(attempt).failedThrowing<LensFailure>()
    }

    private val nameDeserializer: JsonDeserializer<String> = NameSerde

    private fun nestedObject(depth: Int): JSONObject = (2..depth).fold(JSONObject()) { inner, _ -> JSONObject().put("a", inner) }

    private fun String.asJsonRequest() = Request(Method.POST, "/names").header("Content-Type", ContentType.APPLICATION_JSON.value).body(this)

    private object NameSerde : JsonSerde.SchemaAware<String> {

        override val schema: JsonSchema = JSONObject("""{"type":"object","required":["name"],"properties":{"name":{"type":"string","minLength":1}}}""").asSchema()

        override fun serialize(value: String) = JSONObject().put("name", value)

        override fun deserialize(value: JSONObject): String = value.getString("name")
    }

    private object AnyObjectSerde : JsonSerde.SchemaAware<JSONObject> {

        override val schema: JsonSchema = JSONObject("""{"type":"object"}""").asSchema()

        override fun serialize(value: JSONObject) = value

        override fun deserialize(value: JSONObject) = value
    }
}
