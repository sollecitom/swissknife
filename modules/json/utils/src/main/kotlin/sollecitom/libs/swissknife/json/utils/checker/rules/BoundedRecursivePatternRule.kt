package sollecitom.libs.swissknife.json.utils.checker.rules

import org.json.JSONArray
import org.json.JSONObject
import sollecitom.libs.swissknife.compliance.checker.domain.ComplianceRule
import sollecitom.libs.swissknife.json.utils.JsonSchema

/**
 * Refuses a schema whose `pattern` repeats a group without bound (`(…)*`, `(…)+`, `(…){n,}`, or a bound over [MAXIMUM_BOUNDED_REPETITIONS], as in `(…){1,5000}`) unless the same schema also bounds the string's length with a `maxLength` of at most [MAXIMUM_LENGTH].
 * Java's regex engine recurses once per repetition of a quantified group, so such a pattern overflows the stack on long enough input (about 6 KB for a group of two characters), and a stack overflow while reading a request halts the process.
 * A group repeated at most [MAXIMUM_BOUNDED_REPETITIONS] times (`(…)?`, `(…){n}`, `(…){n,m}`) and a repeated character class (`[a-z]+`) don't recurse beyond that, so they pass.
 * It checks every schema within the one it's given, wherever it sits: properties, array items, `oneOf`, `anyOf`, `allOf`, `additionalProperties`, `patternProperties`, `$defs`, and the root itself. It reads the schema's JSON, so it checks schemas read from JSON (`asSchema`, `jsonSchemaAt`), and reports a violation's path as the keys leading to it.
 */
data object BoundedRecursivePatternRule : ComplianceRule<JsonSchema> {

    /** The longest string a schema with an unboundedly repeated group may accept: a matcher's worst case on it stays well within a request thread's stack. */
    const val MAXIMUM_LENGTH = 1_000

    /** The most repetitions a group's own bound may allow before the group counts as repeated without bound. */
    const val MAXIMUM_BOUNDED_REPETITIONS = 1_000

    // Values that hold data, not schemas: a "pattern" inside them is data too.
    private val dataKeywords = setOf("enum", "const", "default", "examples", "example")

    override fun invoke(target: JsonSchema): ComplianceRule.Result<JsonSchema> {

        val source = target.source ?: return ComplianceRule.Result.withViolations(emptySet<Violation>())
        return ComplianceRule.Result.withViolations(source.violations())
    }

    // Walks the schema's JSON without recursing, so a deeply nested schema can't overflow the stack either.
    private fun JSONObject.violations(): Set<Violation> {

        val violations = mutableSetOf<Violation>()
        val pending = ArrayDeque<Pair<Any?, List<String>>>().apply { addLast(this@violations to emptyList()) }
        while (pending.isNotEmpty()) {
            val (node, path) = pending.removeLast()
            when (node) {
                is JSONObject -> {
                    node.violation(path)?.let(violations::add)
                    node.keySet().filterNot { it in dataKeywords }.forEach { key -> pending.addLast(node.opt(key) to path + key) }
                }
                is JSONArray -> (0 until node.length()).forEach { index -> pending.addLast(node.opt(index) to path + index.toString()) }
            }
        }
        return violations
    }

    private fun JSONObject.violation(path: List<String>): Violation? {

        val pattern = opt("pattern") as? String ?: return null
        if (!pattern.repeatsAGroupWithoutBound()) return null
        val maxLength = (opt("maxLength") as? Number)?.toLong()
        return if (maxLength != null && maxLength <= MAXIMUM_LENGTH) null else Violation(path, pattern, maxLength)
    }

    // Reads the pattern's syntax only as far as telling a group's closing parenthesis from an escaped one or one inside a character class.
    internal fun String.repeatsAGroupWithoutBound(): Boolean {

        var index = 0
        var inCharacterClass = false
        while (index < length) {
            when (this[index]) {
                '\\' -> index++
                '[' -> inCharacterClass = true
                ']' -> inCharacterClass = false
                ')' -> if (!inCharacterClass && isUnboundedQuantifierAt(index + 1)) return true
            }
            index++
        }
        return false
    }

    private fun String.isUnboundedQuantifierAt(index: Int): Boolean = when (getOrNull(index)) {
        '*', '+' -> true
        '{' -> substring(index + 1).substringBefore('}', missingDelimiterValue = "").let { bounds -> bounds.allowsMoreThanTheMaximum() }
        else -> false
    }

    // "n," allows any number; "n,m" allows m; "n" allows n. A bound too large to read allows more than the maximum.
    private fun String.allowsMoreThanTheMaximum(): Boolean {

        if (endsWith(',')) return true
        val upper = substringAfter(',').trim()
        return (upper.toLongOrNull() ?: return true) > MAXIMUM_BOUNDED_REPETITIONS
    }

    data class Violation(val path: List<String>, val pattern: String, val maxLength: Long?) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't repeat a group without bound (or more than $MAXIMUM_BOUNDED_REPETITIONS times) in a pattern unless it caps the length with a maxLength of at most $MAXIMUM_LENGTH, but pattern '$pattern' has ${maxLength?.let { "maxLength $it" } ?: "no maxLength"}${path.location()}"
    }
}
