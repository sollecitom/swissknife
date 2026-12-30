package sollecitom.libs.swissknife.json.utils

import assertk.assertThat
import assertk.assertions.isNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.onAVirtualThread

// Validation recurses with the JSON's depth where the schema refers to itself, so these use such a schema, on a thread like a request's.
@TestInstance(PER_CLASS)
class JsonSchemaNestingTests {

    private val selfReferringObject = JSONObject().put("type", "object").put("additionalProperties", JSONObject().put("\$ref", "#")).asSchema()
    private val selfReferringArray = JSONObject().put("type", "array").put("items", JSONObject().put("\$ref", "#")).asSchema()

    @Test
    fun `validating an object nested as deeply as validation allows`() {

        val failure = onAVirtualThread { selfReferringObject.validate(nestedObject(JsonSchema.MAX_VALIDATED_NESTING_DEPTH)) }

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an object nested deeper than validation allows`() {

        val attempt = onAVirtualThread { catchingFailures { selfReferringObject.validate(nestedObject(JsonSchema.MAX_VALIDATED_NESTING_DEPTH + 1)) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `validating an array nested as deeply as validation allows`() {

        val failure = onAVirtualThread { selfReferringArray.validate(nestedArray(JsonSchema.MAX_VALIDATED_NESTING_DEPTH)) }

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an array nested deeper than validation allows`() {

        val attempt = onAVirtualThread { catchingFailures { selfReferringArray.validate(nestedArray(JsonSchema.MAX_VALIDATED_NESTING_DEPTH + 1)) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    private fun nestedObject(depth: Int): JSONObject = (2..depth).fold(JSONObject()) { inner, _ -> JSONObject().put("a", inner) }

    private fun nestedArray(depth: Int): JSONArray = (2..depth).fold(JSONArray()) { inner, _ -> JSONArray().put(inner) }
}
