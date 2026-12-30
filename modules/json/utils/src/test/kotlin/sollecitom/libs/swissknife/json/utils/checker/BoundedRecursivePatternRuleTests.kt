package sollecitom.libs.swissknife.json.utils.checker

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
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
import sollecitom.libs.swissknife.json.utils.checker.rules.BoundedRecursivePatternRule.Refusal
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class BoundedRecursivePatternRuleTests {

    @ParameterizedTest
    @MethodSource("refusedPatterns")
    fun `a pattern outside the allow-list is refused, whatever maxLength says`(case: TestArgument<Pair<String, Refusal>>) {

        val (pattern, refusal) = case.value
        val schema = withNameProperty(pattern = pattern, maxLength = 10)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("properties", "name"), pattern = pattern, refusal = refusal))
    }

    private fun refusedPatterns() = parameterizedTestArguments(
        "a group repeated without bound" to ("^[a-z]+(-[a-z]+)*$" to Refusal.GROUP),
        "an optional group" to ("^[a-z]+(-[a-z]+)?$" to Refusal.GROUP),
        "a non-capturing group" to ("^(?:ab){3}$" to Refusal.GROUP),
        "a group repeated at most twice" to ("^(ab){1,2}$" to Refusal.GROUP),
        "a flag" to ("^(?U)[a-z]+$" to Refusal.GROUP),
        "alternation without a group" to ("^[a-z]+$|^[0-9]+$" to Refusal.ALTERNATION),
        "any character" to ("^.{0,100}$" to Refusal.ANY_CHARACTER),
        "a predefined class" to ("^\\w+$" to Refusal.ESCAPE),
        "a linebreak matcher" to ("^\\R*$" to Refusal.ESCAPE),
        "a grapheme cluster" to ("^\\X*$" to Refusal.ESCAPE),
        "a backreference" to ("^([a-z])\\1$" to Refusal.GROUP),
        "a code point escape in a class" to ("^[a-z\\x{1F600}]+$" to Refusal.ESCAPE),
        "a quoted sequence" to ("^\\Q(a)*\\E$" to Refusal.ESCAPE),
        "a negated class" to ("^[^x]{0,100}$" to Refusal.NEGATED_CLASS),
        "an empty class" to ("^[]a]+$" to Refusal.EMPTY_CLASS),
        "a nested class" to ("^[a-z[0-9]]+$" to Refusal.NESTED_CLASS),
        "an intersection" to ("^[a-z&&b]+$" to Refusal.NESTED_CLASS),
        "an unanchored pattern" to ("[a-z]+$" to Refusal.UNANCHORED),
        "a lazy quantifier" to ("^[a-z]+?$" to Refusal.QUANTIFIER_WITHOUT_ATOM),
        "a possessive quantifier" to ("^[a-z]*+$" to Refusal.QUANTIFIER_WITHOUT_ATOM),
        "a quantified anchor" to ("^*a$" to Refusal.QUANTIFIER_WITHOUT_ATOM),
        "a fixed count over the maximum" to ("^[0-9]{${BoundedRecursivePatternRule.MAXIMUM_COUNTED_REPETITIONS + 1}}$" to Refusal.COUNTED_RANGE_OVER_MAXIMUM),
        "a huge fixed count after the variable-width quantifier" to ("^[a-z]*[a-z]{100000}$" to Refusal.COUNTED_RANGE_OVER_MAXIMUM),
        "the largest fixed count Java reads, after the variable-width quantifier" to ("^a*a{999999999}$" to Refusal.COUNTED_RANGE_OVER_MAXIMUM),
        "fixed counts after the variable-width quantifier, wider together than the maximum" to ("^a*" + "[a]{100}".repeat(3) + "$" to Refusal.TOO_WIDE_AFTER_THE_VARIABLE_QUANTIFIER),
        "a counted range over the maximum" to ("^[0-9]{1,${BoundedRecursivePatternRule.MAXIMUM_COUNTED_REPETITIONS + 1}}$" to Refusal.COUNTED_RANGE_OVER_MAXIMUM),
        "two variable-width quantifiers" to ("^[a-z]+-[0-9]*$" to Refusal.TOO_MANY_VARIABLE_WIDTH_QUANTIFIERS),
        "a counted range after an optional character" to ("^a?b{1,2}$" to Refusal.TOO_MANY_VARIABLE_WIDTH_QUANTIFIERS),
        "optional characters in sequence" to ("^" + "a?".repeat(127) + "$" to Refusal.TOO_MANY_VARIABLE_WIDTH_QUANTIFIERS),
        "2,000 optional classes" to ("^" + "[a-z]?".repeat(2_000) + "$" to Refusal.TOO_LONG),
        "one character longer than the maximum" to ("^" + "a".repeat(BoundedRecursivePatternRule.MAXIMUM_PATTERN_LENGTH) to Refusal.TOO_LONG),
        "a character outside the Basic Multilingual Plane" to ("^\uD83D\uDE00+$" to Refusal.OUTSIDE_THE_BASIC_MULTILINGUAL_PLANE),
        "an unbalanced bracket" to ("^a]$" to Refusal.UNRECOGNISED),
    )

    // Java can't compile these, so no schema can hold them; the reader refuses them all the same, rather than reading past them.
    @ParameterizedTest
    @MethodSource("patternsJavaCantCompile")
    fun `a pattern Java can't compile is refused by the reader too`(case: TestArgument<Pair<String, Refusal>>) {

        val (pattern, refusal) = case.value

        val refused = BoundedRecursivePatternRule.run { pattern.refusalOrNull() }

        assertThat(refused).isEqualTo(refusal)
    }

    private fun patternsJavaCantCompile() = parameterizedTestArguments(
        "an unclosed class" to ("^[a-z+$" to Refusal.UNCLOSED_CLASS),
        "a bound with no minimum" to ("^a{,5}$" to Refusal.MALFORMED_BOUND),
        "a bound whose maximum is below its minimum" to ("^a{5,2}$" to Refusal.MALFORMED_BOUND),
        "an unclosed bound" to ("^a{5$" to Refusal.MALFORMED_BOUND),
    )

    @ParameterizedTest
    @MethodSource("acceptedPatterns")
    fun `a pattern within the allow-list is accepted`(pattern: TestArgument<String>) {

        val schema = withNameProperty(pattern = pattern.value, maxLength = null)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isCompliant()
    }

    private fun acceptedPatterns() = parameterizedTestArguments(
        "a repeated character class, as currency amounts' units" to "^[0-9]{1,100}$",
        "a repeated character class, as the invocation context header's" to "^[A-Za-z0-9_-]+$",
        "escaped punctuation, in a class and out of it" to "^[a-z\\-\\]]+\\.com$",
        "a range spanning the surrogates" to "^[ -\uFFFF]+$",
        "one variable-width quantifier, and fixed counts" to "^a{2}[0-9]{1,2}e{3}f{4}$",
        "as long as the maximum, with one variable-width quantifier" to ("^a?" + "x".repeat(BoundedRecursivePatternRule.MAXIMUM_PATTERN_LENGTH - 4) + "$").also { check(it.length == BoundedRecursivePatternRule.MAXIMUM_PATTERN_LENGTH) },
        "a fixed count at the maximum" to "^[0-9]{${BoundedRecursivePatternRule.MAXIMUM_COUNTED_REPETITIONS}}$",
        "fixed counts after the variable-width quantifier, as wide together as the maximum" to "^a*[a]{100}[a]{100}" + "b".repeat(56) + "$",
        "anchors only" to "^$",
    )

    @ParameterizedTest
    @MethodSource("schemasWithARefusedPatternSomewhere")
    fun `a refused pattern is found wherever it sits in the schema's JSON`(case: TestArgument<Pair<String, List<String>>>) {

        val (schemaJson, path) = case.value
        val schema = JSONObject(schemaJson).asSchema()

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = path, pattern = REFUSED, refusal = Refusal.GROUP))
    }

    private fun schemasWithARefusedPatternSomewhere() = parameterizedTestArguments(
        "the root, a string schema" to ("""{"type": "string", "pattern": ${q(REFUSED)}}""" to emptyList()),
        "a nested property" to ("""{"type": "object", "properties": {"outer": {"type": "object", "properties": {"host": {"type": "string", "pattern": ${q(REFUSED)}}}}}}""" to listOf("properties", "outer", "properties", "host")),
        "the items of an array of strings" to ("""{"type": "array", "items": {"type": "string", "pattern": ${q(REFUSED)}}}""" to listOf("items")),
        "a oneOf" to ("""{"oneOf": [{"type": "integer"}, {"type": "string", "pattern": ${q(REFUSED)}}]}""" to listOf("oneOf", "1")),
        "a definition" to ("""{"${'$'}defs": {"host": {"type": "string", "pattern": ${q(REFUSED)}}}, "${'$'}ref": "#/${'$'}defs/host"}""" to listOf("\$defs", "host")),
        "a draft-07 definition" to ("""{"definitions": {"host": {"type": "string", "pattern": ${q(REFUSED)}}}, "${'$'}ref": "#/definitions/host"}""" to listOf("definitions", "host")),
        "an unknown key a reference points at" to ("""{"${'$'}ref": "#/foo/bar", "foo": {"bar": {"type": "string", "pattern": ${q(REFUSED)}}}}""" to listOf("foo", "bar")),
        "an example a reference points at" to ("""{"${'$'}ref": "#/examples/0", "examples": [{"pattern": ${q(REFUSED)}}]}""" to listOf("examples", "0")),
        "a default" to ("""{"type": "object", "default": {"pattern": ${q(REFUSED)}}}""" to listOf("default")),
        "an enum value" to ("""{"enum": [{"pattern": ${q(REFUSED)}}]}""" to listOf("enum", "0")),
        "a property named pattern" to ("""{"type": "object", "properties": {"pattern": {"type": "string", "pattern": ${q(REFUSED)}}}}""" to listOf("properties", "pattern")),
    )

    @Test
    fun `a refused patternProperties key is found`() {

        val schema = JSONObject("""{"type": "object", "patternProperties": {${q(REFUSED)}: {"type": "string"}, "^x-[a-z]+$": {"type": "string"}}}""").asSchema()

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.Violation(path = listOf("patternProperties"), pattern = REFUSED, refusal = Refusal.GROUP))
    }

    @Test
    fun `a schema with no JSON source can't be checked`() {

        val schema = JsonSchema(value = JSONObject("""{"type": "string"}""").asSchema().value)

        val result = schema.checkAgainstRules(BoundedRecursivePatternRule)

        assertThat(result).isNotCompliantWithOnlyViolation(BoundedRecursivePatternRule.UnreadableSchema)
    }

    @ParameterizedTest
    @MethodSource("worstAcceptedPatterns")
    fun `matching the worst accepted patterns at the validation depth cap on a small stack stays within it`(case: TestArgument<Pair<String, String>>) {

        val (pattern, value) = case.value
        val schema = selfReferringWithPattern(pattern)
        assertThat(BoundedRecursivePatternRule.run { pattern.refusalOrNull() }).isNull()

        val outcome = onASmallStack { catchingFailures { schema.validate(nestedTo(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH, value)) } }

        assertThat(outcome.isSuccess).isTrue()
    }

    // Each matches as far into the pattern as it can, where the matcher's recursion is deepest. Literals in a row compile to one node, so the deepest patterns are classes or anchors, each its own node calling the next.
    private fun worstAcceptedPatterns() = parameterizedTestArguments(
        "a repeated class on a long value" to ("^[a-z]+$" to "a".repeat(100_000) + "!"),
        "a counted range at its maximum, on characters of different widths" to ("^[ -\uFFFF]{0,${BoundedRecursivePatternRule.MAXIMUM_COUNTED_REPETITIONS}}$" to "a\uD83D\uDE00".repeat(1_000)),
        "the most character classes a pattern can hold, matched up to its end" to ("^" + "[a]".repeat(CLASSES) + "$" to "a".repeat(CLASSES) + "!"),
        "the most anchors a pattern can hold, all matching" to ("^" + "$".repeat(BoundedRecursivePatternRule.MAXIMUM_PATTERN_LENGTH - 1) to ""),
        "the one quantifier, then the most classes the rest can hold" to ("^[a]?" + "[a]".repeat(CLASSES - 2) + "$" to "a".repeat(CLASSES) + "!"),
    )

    // An object that may hold an object of its own kind under "next", and a string under "value" matching [pattern].
    private fun selfReferringWithPattern(pattern: String): JsonSchema = JSONObject()
        .put("type", "object")
        .put("properties", JSONObject().put("next", JSONObject().put("\$ref", "#")).put("value", JSONObject().put("type", "string").put("pattern", pattern)))
        .asSchema()

    // [depth] levels of objects, the deepest holding [value].
    private fun nestedTo(depth: Int, value: String): JSONObject = (2..depth).fold(JSONObject().put("value", value)) { inner, _ -> JSONObject().put("next", inner) }

    private fun withNameProperty(pattern: String, maxLength: Int?): JsonSchema {

        val property = JSONObject().put("type", "string").put("pattern", pattern).apply { if (maxLength != null) put("maxLength", maxLength) }
        return JSONObject().put("type", "object").put("additionalProperties", false).put("properties", JSONObject().put("name", property)).asSchema()
    }

    private fun q(text: String): String = JSONObject.quote(text)

    private companion object {
        // The most one-character classes fitting between a pattern's leading ^ and trailing $.
        const val CLASSES = (BoundedRecursivePatternRule.MAXIMUM_PATTERN_LENGTH - 2) / 3
        const val REFUSED = "^[a-z]+(-[a-z]+)*$"
    }
}
