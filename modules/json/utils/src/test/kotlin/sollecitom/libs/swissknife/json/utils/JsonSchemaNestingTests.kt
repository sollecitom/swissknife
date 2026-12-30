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
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack

// Validation recurses with the JSON's depth where the schema refers to itself, so these use such a schema; the default depth's tests run on the smallest stack a service runs with.
@TestInstance(PER_CLASS)
class JsonSchemaNestingTests {

    private val selfReferringObject = JSONObject().put("type", "object").put("additionalProperties", JSONObject().put("\$ref", "#")).asSchema()
    private val selfReferringArray = JSONObject().put("type", "array").put("items", JSONObject().put("\$ref", "#")).asSchema()

    @Test
    fun `validating an object nested as deeply as validation allows`() {

        val failure = onASmallStack { selfReferringObject.validate(nestedObject(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH)) }

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an object nested deeper than validation allows`() {

        val attempt = onASmallStack { catchingFailures { selfReferringObject.validate(nestedObject(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1)) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `validating an array nested as deeply as validation allows`() {

        val failure = onASmallStack { selfReferringArray.validate(nestedArray(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH)) }

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an array nested deeper than validation allows`() {

        val attempt = onASmallStack { catchingFailures { selfReferringArray.validate(nestedArray(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1)) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `validating an object nested as deeply as a raised depth allows`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8

        val failure = selfReferringObject.validate(nestedObject(raisedDepth), maxNestingDepth = raisedDepth)

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an object nested deeper than a raised depth allows`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8

        val attempt = catchingFailures { selfReferringObject.validate(nestedObject(raisedDepth + 1), maxNestingDepth = raisedDepth) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `validating an array nested as deeply as a lowered depth allows`() {

        val loweredDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH / 2

        val failure = selfReferringArray.validate(nestedArray(loweredDepth), maxNestingDepth = loweredDepth)

        assertThat(failure).isNull()
    }

    @Test
    fun `attempting to validate an array nested deeper than a lowered depth allows`() {

        val loweredDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH / 2

        val attempt = catchingFailures { selfReferringArray.validate(nestedArray(loweredDepth + 1), maxNestingDepth = loweredDepth) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    private fun nestedObject(depth: Int): JSONObject = (2..depth).fold(JSONObject()) { inner, _ -> JSONObject().put("a", inner) }

    private fun nestedArray(depth: Int): JSONArray = (2..depth).fold(JSONArray()) { inner, _ -> JSONArray().put(inner) }
}
