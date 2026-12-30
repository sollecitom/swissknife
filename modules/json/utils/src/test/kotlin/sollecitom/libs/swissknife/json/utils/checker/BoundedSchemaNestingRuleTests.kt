package sollecitom.libs.swissknife.json.utils.checker

import assertk.assertThat
import assertk.assertions.contains
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.compliance.checker.domain.checkAgainstRules
import sollecitom.libs.swissknife.compliance.checker.test.utils.isCompliant
import sollecitom.libs.swissknife.compliance.checker.test.utils.isNotCompliantWithOnlyViolation
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.asSchema
import sollecitom.libs.swissknife.json.utils.checker.rules.BoundedSchemaNestingRule
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class BoundedSchemaNestingRuleTests {

    @ParameterizedTest
    @MethodSource("schemasReferringToThemselves")
    fun `a schema referring to itself is refused`(schemaJson: TestArgument<String>) {

        val schema = JSONObject(schemaJson.value).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule)

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.Cycle, JsonSchema> { violation -> assertThat(violation.location).contains("#") }
    }

    private fun schemasReferringToThemselves() = parameterizedTestArguments(
        "through additionalProperties" to """{"type": "object", "additionalProperties": {"${'$'}ref": "#"}}""",
        "through items" to """{"type": "array", "items": {"${'$'}ref": "#"}}""",
        "through a property" to """{"type": "object", "properties": {"next": {"${'$'}ref": "#"}}}""",
        "through a definition referring to another" to """{"${'$'}defs": {"a": {"type": "object", "properties": {"b": {"${'$'}ref": "#/${'$'}defs/b"}}}, "b": {"type": "array", "items": {"${'$'}ref": "#/${'$'}defs/a"}}}, "${'$'}ref": "#/${'$'}defs/a"}""",
        "through allOf, at the same level" to """{"allOf": [{"${'$'}ref": "#"}]}""",
        "through anyOf in a property" to """{"type": "object", "properties": {"x": {"anyOf": [{"type": "string"}, {"${'$'}ref": "#"}]}}}""",
    )

    @Test
    fun `a schema nesting values as deep as the maximum is accepted`() {

        val schema = nestedProperties(levels = BoundedSchemaNestingRule.MAXIMUM_NESTING_DEPTH).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule)

        assertThat(result).isCompliant()
    }

    @Test
    fun `a schema nesting values one level deeper than the maximum is refused`() {

        val schema = nestedProperties(levels = BoundedSchemaNestingRule.MAXIMUM_NESTING_DEPTH + 1).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = BoundedSchemaNestingRule.MAXIMUM_NESTING_DEPTH + 1))
    }

    @Test
    fun `depth adds up through references, combinators and arrays`() {

        val levels = BoundedSchemaNestingRule.MAXIMUM_NESTING_DEPTH - 1
        val inner = nestedProperties(levels = levels)
        val schema = JSONObject()
            .put("\$defs", JSONObject().put("inner", inner))
            .put("type", "array")
            .put("items", JSONObject().put("oneOf", listOf(JSONObject().put("type", "string"), JSONObject().put("\$ref", "#/\$defs/inner"))))
        val twice = JSONObject().put("\$defs", JSONObject().put("half", schema)).put("type", "object").put("properties", JSONObject().put("a", JSONObject().put("\$ref", "#/\$defs/half")))

        val result = twice.asSchema().checkAgainstRules(BoundedSchemaNestingRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = 2 + levels))
    }

    @Test
    fun `a schema many others refer to, nested shallowly, is accepted`() {

        val shared = JSONObject().put("type", "object").put("properties", JSONObject().put("id", JSONObject().put("type", "string")))
        val properties = (1..200).fold(JSONObject()) { all, index -> all.put("p$index", JSONObject().put("\$ref", "#/\$defs/shared")) }
        val schema = JSONObject().put("\$defs", JSONObject().put("shared", shared)).put("type", "object").put("properties", properties)

        val result = schema.asSchema().checkAgainstRules(BoundedSchemaNestingRule)

        assertThat(result).isCompliant()
    }

    // An object schema whose one property is an object schema, and so on, [levels] objects deep, the innermost holding a string.
    private fun nestedProperties(levels: Int): JSONObject = (2..levels).fold(objectWithString()) { inner, _ -> JSONObject().put("type", "object").put("properties", JSONObject().put("next", inner)) }

    private fun objectWithString(): JSONObject = JSONObject().put("type", "object").put("properties", JSONObject().put("value", JSONObject().put("type", "string")))
}
