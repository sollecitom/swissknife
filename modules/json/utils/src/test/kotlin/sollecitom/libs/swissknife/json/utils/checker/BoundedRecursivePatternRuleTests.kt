package sollecitom.libs.swissknife.json.utils.checker

import assertk.assertThat
import assertk.assertions.isNotNull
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
import sollecitom.libs.swissknife.json.utils.checker.rules.BoundedRecursivePatternRule
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class BoundedRecursivePatternRuleTests {

    @ParameterizedTest
    @MethodSource("patternsRepeatingAGroupWithoutBound")
    fun `a pattern repeating a group without bound, with no maxLength`(pattern: TestArgument<String>) {

        val schema = withNameProperty(pattern = pattern.value, maxLength = null)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("properties", "name"), pattern = pattern.value, maxLength = null))
    }

    private fun patternsRepeatingAGroupWithoutBound() = parameterizedTestArguments(
        "zero or more" to "^[a-z]+(-[a-z]+)*$",
        "one or more" to "^([a-z]+\\.)+[a-z]+$",
        "at least some" to "^(ab){2,}$",
        "a non-capturing group" to "^(?:-[a-z]+)*$",
        "a bound over the maximum" to "^[a-z]+(-[a-z]+){1,5000}$",
        "a non-capturing group with a bound over the maximum" to "^[a-z]+(?:-[a-z]+){1,5000}$",
        "a far larger bound" to "^a(-b){1,100000}$",
        "a fixed count over the maximum" to "^(ab){1001}$",
    )

    @Test
    fun `a pattern repeating a group without bound, with a maxLength over the maximum`() {

        val pattern = "^[a-z]+(-[a-z]+)*$"
        val schema = withNameProperty(pattern = pattern, maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH + 1)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("properties", "name"), pattern = pattern, maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH + 1L))
    }

    @Test
    fun `a pattern repeating a group without bound, with a maxLength of the maximum`() {

        val schema = withNameProperty(pattern = "^[a-z]+(-[a-z]+)*$", maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isCompliant()
    }

    @ParameterizedTest
    @MethodSource("patternsNotRepeatingAGroupWithoutBound")
    fun `a pattern that doesn't repeat a group without bound needs no maxLength`(pattern: TestArgument<String>) {

        val schema = withNameProperty(pattern = pattern.value, maxLength = null)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isCompliant()
    }

    private fun patternsNotRepeatingAGroupWithoutBound() = parameterizedTestArguments(
        "a repeated character class" to "^[0-9]{1,100}$",
        "an optional group" to "^[a-z]+(-[a-z]+)?$",
        "a group repeated a fixed number of times" to "^(ab){3}$",
        "a group repeated a bounded number of times" to "^(ab){1,5}$",
        "a group repeated up to the maximum" to "^(ab){1,1000}$",
        "an escaped parenthesis" to "^\\(a\\)+$",
        "a parenthesis in a character class" to "^[()]+$",
    )

    @ParameterizedTest
    @MethodSource("schemasWithAnUnboundedPatternSomewhere")
    fun `a pattern repeating a group without bound is found wherever its schema sits`(case: TestArgument<Pair<String, List<String>>>) {

        val (schemaJson, path) = case.value
        val schema = JSONObject(schemaJson).asSchema()

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = path, pattern = UNBOUNDED, maxLength = null))
    }

    private fun schemasWithAnUnboundedPatternSomewhere() = parameterizedTestArguments(
        "the root, a string schema" to ("""{"type": "string", "pattern": ${q(UNBOUNDED)}}""" to emptyList()),
        "a nested property" to ("""{"type": "object", "properties": {"outer": {"type": "object", "properties": {"host": {"type": "string", "pattern": ${q(UNBOUNDED)}}}}}}""" to listOf("properties", "outer", "properties", "host")),
        "the items of an array of strings" to ("""{"type": "array", "items": {"type": "string", "pattern": ${q(UNBOUNDED)}}}""" to listOf("items")),
        "a oneOf" to ("""{"oneOf": [{"type": "integer"}, {"type": "string", "pattern": ${q(UNBOUNDED)}}]}""" to listOf("oneOf", "1")),
        "an anyOf" to ("""{"anyOf": [{"type": "string", "pattern": ${q(UNBOUNDED)}}]}""" to listOf("anyOf", "0")),
        "an allOf" to ("""{"allOf": [{"type": "string"}, {"pattern": ${q(UNBOUNDED)}}]}""" to listOf("allOf", "1")),
        "additionalProperties" to ("""{"type": "object", "additionalProperties": {"type": "string", "pattern": ${q(UNBOUNDED)}}}""" to listOf("additionalProperties")),
        "patternProperties" to ("""{"type": "object", "patternProperties": {"^x-": {"type": "string", "pattern": ${q(UNBOUNDED)}}}}""" to listOf("patternProperties", "^x-")),
        "a definition" to ("""{"${'$'}defs": {"host": {"type": "string", "pattern": ${q(UNBOUNDED)}}}, "${'$'}ref": "#/${'$'}defs/host"}""" to listOf("\$defs", "host")),
    )

    @Test
    fun `a pattern inside an example is data, not a schema`() {

        val schema = JSONObject("""{"type": "object", "examples": [{"pattern": ${q(UNBOUNDED)}}]}""").asSchema()

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isCompliant()
    }

    @Test
    fun `matching the worst case of the longest accepted string on a small stack stays within it`() {

        val schema = withNameProperty(pattern = "^(a)*$", maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH)
        val worstCase = "a".repeat(BoundedRecursivePatternRule.MAXIMUM_LENGTH - 1) + "!"

        val failure = onASmallStack { schema.validate(JSONObject().put("name", worstCase)) }

        assertThat(failure).isNotNull()
    }

    private fun withNameProperty(pattern: String, maxLength: Int?): JsonSchema {

        val property = JSONObject().put("type", "string").put("pattern", pattern).apply { if (maxLength != null) put("maxLength", maxLength) }
        return JSONObject().put("type", "object").put("additionalProperties", false).put("properties", JSONObject().put("name", property)).asSchema()
    }

    private fun q(text: String): String = JSONObject.quote(text)

    private companion object {
        const val UNBOUNDED = "^[a-z]+(-[a-z]+)*$"
    }
}
