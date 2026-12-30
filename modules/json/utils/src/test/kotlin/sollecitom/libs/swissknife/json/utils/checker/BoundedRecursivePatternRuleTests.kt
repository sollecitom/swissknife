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
import sollecitom.libs.swissknife.test.utils.execution.utils.onAVirtualThread
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class BoundedRecursivePatternRuleTests {

    @ParameterizedTest
    @MethodSource("patternsRepeatingAGroupWithoutBound")
    fun `a pattern repeating a group without bound, with no maxLength`(pattern: TestArgument<String>) {

        val schema = withNameProperty(pattern = pattern.value, maxLength = null)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("name"), pattern = pattern.value, maxLength = null))
    }

    private fun patternsRepeatingAGroupWithoutBound() = parameterizedTestArguments(
        "zero or more" to "^[a-z]+(-[a-z]+)*$",
        "one or more" to "^([a-z]+\\.)+[a-z]+$",
        "at least some" to "^(ab){2,}$",
        "a non-capturing group" to "^(?:-[a-z]+)*$",
    )

    @Test
    fun `a pattern repeating a group without bound, with a maxLength over the maximum`() {

        val pattern = "^[a-z]+(-[a-z]+)*$"
        val schema = withNameProperty(pattern = pattern, maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH + 1)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("name"), pattern = pattern, maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH + 1))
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
        "an escaped parenthesis" to "^\\(a\\)+$",
        "a parenthesis in a character class" to "^[()]+$",
    )

    @Test
    fun `a nested property is reported with its path`() {

        val pattern = "^([a-z]+\\.)+[a-z]+$"
        val schema = JSONObject("""{"type": "object", "additionalProperties": false, "properties": {"outer": {"type": "object", "additionalProperties": false, "properties": {"host": {"type": "string", "pattern": ${JSONObject.quote(pattern)}}}}}}""").asSchema()

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("outer", "host"), pattern = pattern, maxLength = null))
    }

    @Test
    fun `matching the worst case of the longest accepted string on a request thread stays within its stack`() {

        val schema = withNameProperty(pattern = "^[a-z]+(-[a-z]+)*$", maxLength = BoundedRecursivePatternRule.MAXIMUM_LENGTH)
        val worstCase = "a" + "-b".repeat((BoundedRecursivePatternRule.MAXIMUM_LENGTH - 2) / 2) + "!"

        val failure = onAVirtualThread { schema.validate(JSONObject().put("name", worstCase)) }

        assertThat(failure).isNotNull()
    }

    private fun withNameProperty(pattern: String, maxLength: Int?): JsonSchema {

        val property = JSONObject().put("type", "string").put("pattern", pattern).apply { if (maxLength != null) put("maxLength", maxLength) }
        return JSONObject().put("type", "object").put("additionalProperties", false).put("properties", JSONObject().put("name", property)).asSchema()
    }
}
