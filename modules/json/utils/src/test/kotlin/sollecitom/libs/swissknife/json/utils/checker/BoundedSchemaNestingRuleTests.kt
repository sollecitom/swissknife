package sollecitom.libs.swissknife.json.utils.checker

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isGreaterThan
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

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.Cycle, JsonSchema> { violation -> assertThat(violation.location).contains("#") }
    }

    private fun schemasReferringToThemselves() = parameterizedTestArguments(
        "through additionalProperties" to """{"type": "object", "additionalProperties": {"${'$'}ref": "#"}}""",
        "through items" to """{"type": "array", "items": {"${'$'}ref": "#"}}""",
        "through a property" to """{"type": "object", "properties": {"next": {"${'$'}ref": "#"}}}""",
        "through a definition referring to another" to """{"${'$'}defs": {"a": {"type": "object", "properties": {"b": {"${'$'}ref": "#/${'$'}defs/b"}}}, "b": {"type": "array", "items": {"${'$'}ref": "#/${'$'}defs/a"}}}, "${'$'}ref": "#/${'$'}defs/a"}""",
        "through allOf, at the same level" to """{"allOf": [{"${'$'}ref": "#"}]}""",
        "through unevaluatedProperties" to """{"${'$'}defs": {"n": {"type": "object", "unevaluatedProperties": {"${'$'}ref": "#/${'$'}defs/n"}}}, "${'$'}ref": "#/${'$'}defs/n"}""",
        "through unevaluatedItems" to """{"${'$'}defs": {"n": {"type": "array", "unevaluatedItems": {"${'$'}ref": "#/${'$'}defs/n"}}}, "${'$'}ref": "#/${'$'}defs/n"}""",
        "through anyOf in a property" to """{"type": "object", "properties": {"x": {"anyOf": [{"type": "string"}, {"${'$'}ref": "#"}]}}}""",
    )

    @Test
    fun `a schema nesting values as deep as the maximum is accepted`() {

        val schema = nestedProperties(levels = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    @Test
    fun `a schema nesting values one level deeper than the maximum is refused`() {

        val schema = nestedProperties(levels = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1, maxNestingDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH))
    }

    @Test
    fun `checking a schema nesting values as deep as a raised depth`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8
        val schema = nestedProperties(levels = raisedDepth).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule(maxNestingDepth = raisedDepth))

        assertThat(result).isCompliant()
    }

    @Test
    fun `checking a schema nesting values one level deeper than a raised depth`() {

        val raisedDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 8
        val schema = nestedProperties(levels = raisedDepth + 1).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule(maxNestingDepth = raisedDepth))

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = raisedDepth + 1, maxNestingDepth = raisedDepth))
    }

    @Test
    fun `checking a schema nesting values one level deeper than a lowered depth`() {

        val loweredDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH / 2
        val schema = nestedProperties(levels = loweredDepth + 1).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule(maxNestingDepth = loweredDepth))

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = loweredDepth + 1, maxNestingDepth = loweredDepth))
    }

    @Test
    fun `depth adds up through references, combinators and arrays`() {

        val levels = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH - 1
        val definitions = JSONObject()
            .put("inner", nestedProperties(levels = levels))
            .put("half", JSONObject().put("type", "array").put("items", JSONObject().put("oneOf", listOf(JSONObject().put("type", "string"), JSONObject().put("\$ref", "#/\$defs/inner")))))
        val twice = JSONObject().put("\$defs", definitions).put("type", "object").put("properties", JSONObject().put("a", JSONObject().put("\$ref", "#/\$defs/half")))

        val result = twice.asSchema().checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedSchemaNestingRule.TooDeep(depth = 2 + levels, maxNestingDepth = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH))
    }

    @Test
    fun `a chain of combinators longer than the path allows is refused, though it nests no values`() {

        val schema = (1..300).fold(JSONObject().put("type", "string")) { inner, _ -> JSONObject().put("allOf", listOf(inner)) }.asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.TooLong, JsonSchema> { violation -> assertThat(violation.steps).isGreaterThan(BoundedSchemaNestingRule.MAXIMUM_PATH_LENGTH) }
    }

    // Each level an allOf, then an anyOf, then a oneOf, then an object whose property refers to the next level: within the value levels allowed, but many steps a level.
    @Test
    fun `combinators stacked on every level of a schema within the value levels allowed are refused`() {

        val levels = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH
        val definitions = (1..levels).fold(JSONObject()) { all, level ->
            val next = if (level == levels) JSONObject().put("type", "string") else JSONObject().put("\$ref", "#/\$defs/level${level + 1}")
            val objectSchema = JSONObject().put("type", "object").put("properties", JSONObject().put("a", next))
            all.put("level$level", JSONObject().put("allOf", listOf(JSONObject().put("anyOf", listOf(JSONObject().put("oneOf", listOf(objectSchema)))))))
        }
        val schema = JSONObject().put("\$defs", definitions).put("\$ref", "#/\$defs/level1").asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.TooLong, JsonSchema> { violation -> assertThat(violation.steps).isGreaterThan(BoundedSchemaNestingRule.MAXIMUM_PATH_LENGTH) }
    }

    @Test
    fun `a schema with more paths than allowed, though short, is refused`() {

        val schema = branchingLevels(branches = 4, levels = 8).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.TooBroad, JsonSchema> { violation -> assertThat(violation.paths).isGreaterThan(BoundedSchemaNestingRule.MAXIMUM_PATHS) }
    }

    @Test
    fun `a schema with thousands of paths, within the cap, is accepted`() {

        val schema = branchingLevels(branches = 4, levels = 7).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    // Each level but the last a oneOf of [branches] references to the next, so the paths multiply by [branches] a level: [branches] to the power of [levels] - 1.
    private fun branchingLevels(branches: Int, levels: Int): JSONObject {
        val definitions = (1..levels).fold(JSONObject()) { all, level ->
            val next = if (level == levels) JSONObject().put("type", "string") else JSONObject().put("oneOf", (1..branches).map { JSONObject().put("\$ref", "#/\$defs/level${level + 1}") })
            all.put("level$level", next)
        }
        return JSONObject().put("\$defs", definitions).put("\$ref", "#/\$defs/level1")
    }

    @Test
    fun `a schema reaching the same array's items by more paths than allowed is refused`() {

        val leaves = (1..50).map { inner -> JSONObject().put("items", JSONObject().put("minProperties", inner % 2)) }
        val schema = JSONObject().put("oneOf", (1..50).map { JSONObject().put("oneOf", leaves) }).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.TooManyPathsToRepeatedValues, JsonSchema> { violation -> assertThat(violation.paths).isGreaterThan(BoundedSchemaNestingRule.MAXIMUM_PATHS_TO_REPEATED_VALUES) }
    }

    @Test
    fun `a schema reaching the same object's property names by more paths than allowed is refused`() {

        val branches = (1..BoundedSchemaNestingRule.MAXIMUM_PATHS_TO_REPEATED_VALUES + 1).map { index -> JSONObject().put("propertyNames", JSONObject().put("minLength", index)) }
        val schema = JSONObject().put("type", "object").put("anyOf", branches).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.TooManyPathsToRepeatedValues, JsonSchema> { violation -> assertThat(violation.paths).isGreaterThan(BoundedSchemaNestingRule.MAXIMUM_PATHS_TO_REPEATED_VALUES) }
    }

    @Test
    fun `a schema reaching many different arrays' items, each by one path, is accepted`() {

        val properties = (1..20).fold(JSONObject()) { all, index -> all.put("list$index", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))) }
        val schema = JSONObject().put("type", "object").put("properties", properties).put("additionalProperties", JSONObject().put("type", "string")).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    @Test
    fun `a schema reaching the same array's items by as many paths as allowed is accepted`() {

        val branches = (1..BoundedSchemaNestingRule.MAXIMUM_PATHS_TO_REPEATED_VALUES).map { index -> JSONObject().put("items", JSONObject().put("minProperties", index)) }
        val schema = JSONObject().put("type", "array").put("anyOf", branches).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    @ParameterizedTest
    @MethodSource("schemasWithDynamicReferences")
    fun `a schema using a dynamic reference is refused`(schemaJson: TestArgument<String>) {

        val schema = JSONObject(schemaJson.value).asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isNotCompliantWithOnlyViolation<BoundedSchemaNestingRule.DynamicReference, JsonSchema> { violation -> assertThat(violation.location).contains("#") }
    }

    private fun schemasWithDynamicReferences() = parameterizedTestArguments(
        "a dynamic anchor" to """{"${'$'}dynamicAnchor": "node", "type": "object", "properties": {"a": {"type": "string"}}}""",
        "a dynamic reference" to """{"type": "object", "properties": {"a": {"${'$'}dynamicRef": "#/${'$'}defs/leaf"}}, "${'$'}defs": {"leaf": {"type": "string"}}}""",
    )

    @Test
    fun `a schema like the workspace's deepest, with references on every level, is accepted`() {

        val levels = 12
        val definitions = (1..levels).fold(JSONObject()) { all, level ->
            val next = if (level == levels) JSONObject().put("type", "string") else JSONObject().put("\$ref", "#/\$defs/level${level + 1}")
            all.put("level$level", JSONObject().put("type", "object").put("additionalProperties", false).put("properties", JSONObject().put("id", JSONObject().put("type", "string")).put("next", next)))
        }
        val schema = JSONObject().put("\$defs", definitions).put("\$ref", "#/\$defs/level1").asSchema()

        val result = schema.checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    @Test
    fun `a schema many others refer to, nested shallowly, is accepted`() {

        val shared = JSONObject().put("type", "object").put("properties", JSONObject().put("id", JSONObject().put("type", "string")))
        val properties = (1..200).fold(JSONObject()) { all, index -> all.put("p$index", JSONObject().put("\$ref", "#/\$defs/shared")) }
        val schema = JSONObject().put("\$defs", JSONObject().put("shared", shared)).put("type", "object").put("properties", properties)

        val result = schema.asSchema().checkAgainstRules(BoundedSchemaNestingRule())

        assertThat(result).isCompliant()
    }

    // An object schema whose one property is an object schema, and so on, [levels] objects deep, the innermost holding a string.
    private fun nestedProperties(levels: Int): JSONObject = (2..levels).fold(objectWithString()) { inner, _ -> JSONObject().put("type", "object").put("properties", JSONObject().put("next", inner)) }

    private fun objectWithString(): JSONObject = JSONObject().put("type", "object").put("properties", JSONObject().put("value", JSONObject().put("type", "string")))
}
