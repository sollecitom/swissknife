package sollecitom.libs.swissknife.json.utils.checker.rules

import org.json.JSONArray
import org.json.JSONObject
import sollecitom.libs.swissknife.compliance.checker.domain.ComplianceRule
import sollecitom.libs.swissknife.json.utils.JsonSchema

/**
 * Accepts only schema patterns that Java's regex engine matches without recursing with the input, in time linear in it.
 * A stack overflow while reading a request halts the process, and `java.util.regex` recurses once per repetition of a quantified group, and once per change of match width in a greedy counted range, so this is an allow-list, not a list of what's dangerous.
 *
 * A `pattern`, and each `patternProperties` key, starts with `^` and is made only of:
 * 1. the anchors `^` and `$`;
 * 2. literal characters inside the Basic Multilingual Plane, not surrogates, written as themselves or, for ASCII punctuation, escaped with a backslash;
 * 3. character classes of such characters and ranges between them, with no negation, nested class, intersection or escape standing for more than one character;
 * 4. on a literal or a class, the greedy quantifiers `*`, `+`, `?`, `{n}` with `n` at most [MAXIMUM_COUNTED_REPETITIONS], `{n,}`, and `{n,m}` with `m` at most [MAXIMUM_COUNTED_REPETITIONS].
 *
 * A pattern is at most [MAXIMUM_PATTERN_LENGTH] characters long, since the matcher recurses as deep as the pattern is long, and has at most [MAXIMUM_VARIABLE_WIDTH_QUANTIFIERS] variable-width quantifier (any but a fixed `{n}`): quantifiers in sequence backtrack polynomially in the input, and optional ones exponentially in their number, while json-sKema runs the pattern whatever `maxLength` says. Anchored at the start, with one such quantifier, a match is tried once and backs off at most once per character, each back-off matching again what follows, at most [MAXIMUM_FIXED_WIDTH_AFTER_THE_VARIABLE_QUANTIFIER] characters, so it's linear in the input.
 * Every allowed atom matches exactly one UTF-16 unit, so its greedy loop never recurses; groups, alternation, flags, backreferences and anything the reader doesn't recognise are refused, whatever `maxLength` says.
 *
 * It checks every object anywhere in the schema's JSON that has a string `pattern` or an object `patternProperties`, data such as `examples`, `default` and `enum` included, since a `$ref` can make any of them a schema.
 * So a property merely named `pattern` holding a string is checked too; refusing one that is only data is the safe mistake.
 * A `$ref` to another file isn't followed: each file is checked on its own. A schema with no JSON source can't be checked, and is reported as [UnreadableSchema]. It walks the JSON without recursing, so a deeply nested schema can't overflow the stack either.
 */
data object BoundedRecursivePatternRule : ComplianceRule<JsonSchema> {

    /** The longest pattern accepted, in characters. */
    const val MAXIMUM_PATTERN_LENGTH = 256

    /** The highest count a bound may allow, whether a range (`{n,m}`) or fixed (`{n}`): a fixed count after the variable-width quantifier is matched again on each of its back-offs. */
    const val MAXIMUM_COUNTED_REPETITIONS = 100

    /** The most variable-width quantifiers (`*`, `+`, `?`, `{n,}`, and `{n,m}` with `n < m`) a pattern may have. */
    const val MAXIMUM_VARIABLE_WIDTH_QUANTIFIERS = 1

    /** The most characters the part of a pattern after its variable-width quantifier may match: each back-off of that quantifier matches it again, so this is the constant in the linear cost. */
    const val MAXIMUM_FIXED_WIDTH_AFTER_THE_VARIABLE_QUANTIFIER = 256

    override fun invoke(target: JsonSchema): ComplianceRule.Result<JsonSchema> {

        val source = target.source ?: return ComplianceRule.Result.withViolations(setOf(UnreadableSchema))
        return ComplianceRule.Result.withViolations(source.violations())
    }

    private fun JSONObject.violations(): Set<ComplianceRule.Result.Violation<JsonSchema>> {

        val violations = mutableSetOf<ComplianceRule.Result.Violation<JsonSchema>>()
        val pending = ArrayDeque<Pair<Any?, List<String>>>().apply { addLast(this@violations to emptyList()) }
        while (pending.isNotEmpty()) {
            val (node, path) = pending.removeLast()
            when (node) {
                is JSONObject -> {
                    violations += node.patternViolations(path)
                    node.keySet().forEach { key -> pending.addLast(node.opt(key) to path + key) }
                }
                is JSONArray -> (0 until node.length()).forEach { index -> pending.addLast(node.opt(index) to path + index.toString()) }
            }
        }
        return violations
    }

    private fun JSONObject.patternViolations(path: List<String>): List<Violation> {

        val pattern = (opt("pattern") as? String)?.let { pattern -> pattern.refusalOrNull()?.let { refusal -> Violation(path, pattern, refusal) } }
        val keys = (opt("patternProperties") as? JSONObject)?.keySet().orEmpty().sorted().mapNotNull { key -> key.refusalOrNull()?.let { refusal -> Violation(path + "patternProperties", key, refusal) } }
        return listOfNotNull(pattern) + keys
    }

    /** Why this pattern is refused, or null if it's accepted. It reads the pattern one token at a time, and refuses whatever it doesn't recognise. */
    internal fun String.refusalOrNull(): Refusal? {

        if (length > MAXIMUM_PATTERN_LENGTH) return Refusal.TOO_LONG
        if (!startsWith('^')) return Refusal.UNANCHORED
        var index = 0
        var quantifiable = false
        var variableWidthQuantifiers = 0
        var fixedWidthAfterTheVariableQuantifier = 0
        while (index < length) {
            val character = this[index]
            when (character) {
                '^', '$' -> {
                    quantifiable = false
                    index++
                }
                '\\' -> {
                    if (!getOrNull(index + 1).isEscapedLiteral()) return Refusal.ESCAPE
                    quantifiable = true
                    if (variableWidthQuantifiers > 0) fixedWidthAfterTheVariableQuantifier++
                    index += 2
                }
                '[' -> {
                    when (val end = classEndOrRefusal(index)) {
                        is ClassEnd.At -> index = end.index + 1
                        is ClassEnd.Refused -> return end.refusal
                    }
                    quantifiable = true
                    if (variableWidthQuantifiers > 0) fixedWidthAfterTheVariableQuantifier++
                }
                '*', '+', '?' -> {
                    if (!quantifiable) return Refusal.QUANTIFIER_WITHOUT_ATOM
                    variableWidthQuantifiers++
                    quantifiable = false
                    index++
                }
                '{' -> {
                    if (!quantifiable) return Refusal.QUANTIFIER_WITHOUT_ATOM
                    val bound = boundAt(index) ?: return Refusal.MALFORMED_BOUND
                    if (bound.maximum != null && bound.maximum > MAXIMUM_COUNTED_REPETITIONS) return Refusal.COUNTED_RANGE_OVER_MAXIMUM
                    when {
                        bound.isVariableWidth -> variableWidthQuantifiers++
                        variableWidthQuantifiers > 0 -> fixedWidthAfterTheVariableQuantifier += bound.minimum - 1
                    }
                    quantifiable = false
                    index = bound.end + 1
                }
                '(', ')' -> return Refusal.GROUP
                '|' -> return Refusal.ALTERNATION
                '.' -> return Refusal.ANY_CHARACTER
                ']', '}' -> return Refusal.UNRECOGNISED
                else -> {
                    if (character.isSurrogate()) return Refusal.OUTSIDE_THE_BASIC_MULTILINGUAL_PLANE
                    quantifiable = true
                    if (variableWidthQuantifiers > 0) fixedWidthAfterTheVariableQuantifier++
                    index++
                }
            }
            if (variableWidthQuantifiers > MAXIMUM_VARIABLE_WIDTH_QUANTIFIERS) return Refusal.TOO_MANY_VARIABLE_WIDTH_QUANTIFIERS
            if (fixedWidthAfterTheVariableQuantifier > MAXIMUM_FIXED_WIDTH_AFTER_THE_VARIABLE_QUANTIFIER) return Refusal.TOO_WIDE_AFTER_THE_VARIABLE_QUANTIFIER
        }
        return null
    }

    // The index of the ']' closing the class opened at [start], or why the class is refused.
    private fun String.classEndOrRefusal(start: Int): ClassEnd {

        var index = start + 1
        when (getOrNull(index)) {
            '^' -> return ClassEnd.Refused(Refusal.NEGATED_CLASS)
            ']' -> return ClassEnd.Refused(Refusal.EMPTY_CLASS)
        }
        while (index < length) {
            val character = this[index]
            when {
                character == ']' -> return ClassEnd.At(index)
                character == '[' -> return ClassEnd.Refused(Refusal.NESTED_CLASS)
                character == '&' && getOrNull(index + 1) == '&' -> return ClassEnd.Refused(Refusal.NESTED_CLASS)
                character == '\\' -> {
                    if (!getOrNull(index + 1).isEscapedLiteral()) return ClassEnd.Refused(Refusal.ESCAPE)
                    index++
                }
                character.isSurrogate() -> return ClassEnd.Refused(Refusal.OUTSIDE_THE_BASIC_MULTILINGUAL_PLANE)
            }
            index++
        }
        return ClassEnd.Refused(Refusal.UNCLOSED_CLASS)
    }

    // A bound `{n}`, `{n,}` or `{n,m}` starting at [start], or null if it isn't one (more than nine digits counts as malformed, as does m < n).
    private fun String.boundAt(start: Int): Bound? {

        val end = indexOf('}', start).takeIf { it > start } ?: return null
        val text = substring(start + 1, end)
        val minimum = text.substringBefore(',').toBoundOrNull() ?: return null
        val maximum = when {
            ',' !in text -> minimum
            text.endsWith(',') -> null
            else -> text.substringAfter(',').toBoundOrNull() ?: return null
        }
        if (maximum != null && maximum < minimum) return null
        return Bound(end = end, minimum = minimum, maximum = maximum)
    }

    private fun String.toBoundOrNull(): Int? = takeIf { it.isNotEmpty() && it.length <= 9 && it.all(Char::isDigit) }?.toInt()

    // A backslash before ASCII punctuation is that character, literally; before anything else it's a construct standing for more (a class, a code point, a backreference) or an error.
    private fun Char?.isEscapedLiteral(): Boolean = this != null && this.code in 0x21..0x7E && !isLetterOrDigit()

    private data class Bound(val end: Int, val minimum: Int, val maximum: Int?) {

        val isVariableWidth: Boolean get() = maximum != minimum
    }

    private sealed interface ClassEnd {

        data class At(val index: Int) : ClassEnd
        data class Refused(val refusal: Refusal) : ClassEnd
    }

    /** Why a pattern is refused. */
    enum class Refusal(val description: String) {
        TOO_LONG("it's longer than $MAXIMUM_PATTERN_LENGTH characters"),
        UNANCHORED("it doesn't start with ^"),
        GROUP("it has a group"),
        ALTERNATION("it has an alternation (|)"),
        ANY_CHARACTER("it has '.', which matches characters of different widths"),
        ESCAPE("it has an escape that stands for more than one literal character"),
        NEGATED_CLASS("it has a negated character class"),
        EMPTY_CLASS("it has a character class starting with ']'"),
        NESTED_CLASS("it has a nested character class or an intersection"),
        UNCLOSED_CLASS("it has a character class that isn't closed"),
        QUANTIFIER_WITHOUT_ATOM("it has a quantifier that follows no literal or class, or follows another quantifier (lazy and possessive ones included)"),
        MALFORMED_BOUND("it has a '{' that isn't a bound {n}, {n,} or {n,m}"),
        COUNTED_RANGE_OVER_MAXIMUM("it has a bound allowing more than $MAXIMUM_COUNTED_REPETITIONS repetitions"),
        TOO_WIDE_AFTER_THE_VARIABLE_QUANTIFIER("what follows its variable-width quantifier matches more than $MAXIMUM_FIXED_WIDTH_AFTER_THE_VARIABLE_QUANTIFIER characters"),
        TOO_MANY_VARIABLE_WIDTH_QUANTIFIERS("it has more than $MAXIMUM_VARIABLE_WIDTH_QUANTIFIERS variable-width quantifier"),
        OUTSIDE_THE_BASIC_MULTILINGUAL_PLANE("it has a character outside the Basic Multilingual Plane"),
        UNRECOGNISED("it has a character the rule doesn't recognise as a literal"),
    }

    /** A pattern the rule refuses, at the [path] of keys leading to the object holding it (with `patternProperties` last for one of its keys). */
    data class Violation(val path: List<String>, val pattern: String, val refusal: Refusal) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema pattern '$pattern' isn't one Java's regex engine matches without recursing with the input: ${refusal.description}${path.location()}"
    }

    /** A schema with no JSON source, whose patterns can't be checked. */
    data object UnreadableSchema : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema has no JSON source, so its patterns can't be checked"
    }
}
