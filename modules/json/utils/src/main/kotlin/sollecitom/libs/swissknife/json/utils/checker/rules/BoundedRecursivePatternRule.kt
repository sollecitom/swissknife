package sollecitom.libs.swissknife.json.utils.checker.rules

import com.github.erosb.jsonsKema.MaxLengthSchema
import com.github.erosb.jsonsKema.PatternSchema
import sollecitom.libs.swissknife.compliance.checker.domain.ComplianceRule
import sollecitom.libs.swissknife.json.utils.JsonSchema

/**
 * Refuses a property whose `pattern` repeats a group without bound (`(…)*`, `(…)+`, `(…){n,}`) unless the property also bounds its length with a `maxLength` of at most [MAXIMUM_LENGTH].
 * Java's regex engine recurses once per repetition of a quantified group, so such a pattern overflows the stack on long enough input (about 6 KB for a group of two characters), and a stack overflow while reading a request halts the process.
 * A group repeated a bounded number of times (`(…)?`, `(…){n}`, `(…){n,m}`) and a repeated character class (`[a-z]+`) don't recurse with the input's length, so they pass.
 */
data object BoundedRecursivePatternRule : ComplianceRule<JsonSchema> {

    /** The longest string a property with an unboundedly repeated group may accept: a matcher's worst case on it stays well within a request thread's stack. */
    const val MAXIMUM_LENGTH = 1_000

    override fun invoke(target: JsonSchema): ComplianceRule.Result<JsonSchema> {

        val violations = target.objectSchemas.flatMap { (path, schema) -> schema.properties.mapNotNull { property -> property.violation(path) } }.toSet()
        return ComplianceRule.Result.withViolations(violations)
    }

    private fun JsonSchema.Property.violation(path: List<String>): Violation? {

        val subschemas = schema.value.subschemas()
        val pattern = subschemas.filterIsInstance<PatternSchema>().map { it.pattern.toString() }.firstOrNull { it.repeatsAGroupWithoutBound() } ?: return null
        val maxLength = subschemas.filterIsInstance<MaxLengthSchema>().minOfOrNull { it.maxLength }
        return if (maxLength != null && maxLength <= MAXIMUM_LENGTH) null else Violation(path + name, pattern, maxLength)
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
        '{' -> substring(index).substringBefore('}', missingDelimiterValue = "").let { bounds -> bounds.endsWith(',') }
        else -> false
    }

    data class Violation(val path: List<String>, val pattern: String, val maxLength: Int?) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't repeat a group without bound in a pattern unless it caps the length with a maxLength of at most $MAXIMUM_LENGTH, but pattern '$pattern' has ${maxLength?.let { "maxLength $it" } ?: "no maxLength"}${path.location()}"
    }
}
