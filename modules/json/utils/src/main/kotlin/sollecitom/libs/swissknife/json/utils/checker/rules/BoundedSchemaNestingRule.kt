package sollecitom.libs.swissknife.json.utils.checker.rules

import com.github.erosb.jsonsKema.AllOfSchema
import com.github.erosb.jsonsKema.AnyOfSchema
import com.github.erosb.jsonsKema.CompositeSchema
import com.github.erosb.jsonsKema.DependentSchemasSchema
import com.github.erosb.jsonsKema.IfThenElseSchema
import com.github.erosb.jsonsKema.NotSchema
import com.github.erosb.jsonsKema.OneOfSchema
import com.github.erosb.jsonsKema.ReferenceSchema
import com.github.erosb.jsonsKema.Schema
import sollecitom.libs.swissknife.compliance.checker.domain.ComplianceRule
import sollecitom.libs.swissknife.json.utils.JsonSchema
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Refuses a schema that refers to itself, directly or through others (a `$ref` cycle), or that nests JSON values deeper than [MAXIMUM_NESTING_DEPTH], following every `$ref` the schema resolved, in other files too.
 * Validation recurses as deep as the schema applies to nested values, several stack frames a level, and a stack overflow while reading a request halts the process.
 * A schema passing this rule bounds that depth by itself, so the headroom [JsonSchema.MAX_VALIDATED_NESTING_DEPTH] leaves on a request thread's stack is a checked fact rather than a measurement of today's schemas.
 * Each keyword applying a schema to a nested value (`properties`, `patternProperties`, `additionalProperties`, `items`, `prefixItems`, `contains`, `propertyNames`, `unevaluatedItems`, `unevaluatedProperties`) counts one level; combinators, conditionals and references apply theirs at the same level.
 * It walks the resolved schema without recursing, so a deep or cyclic schema can't overflow the stack while it's checked.
 */
data object BoundedSchemaNestingRule : ComplianceRule<JsonSchema> {

    /** The most levels of nested values a schema may apply to (an object schema with a string property applies to one): the depth [JsonSchema.validate] accepts. */
    const val MAXIMUM_NESTING_DEPTH = JsonSchema.MAX_VALIDATED_NESTING_DEPTH

    override fun invoke(target: JsonSchema): ComplianceRule.Result<JsonSchema> {

        val violation = when (val nesting = target.value.nesting()) {
            is Nesting.Cycle -> Cycle(location = nesting.location)
            is Nesting.Depth -> nesting.levels.takeIf { it > MAXIMUM_NESTING_DEPTH }?.let { TooDeep(depth = it) }
        }
        return ComplianceRule.Result.withViolationOrNull(violation)
    }

    // A depth-first walk with an explicit stack: the levels below each schema are remembered once it's done, so a schema many others refer to is walked once, and reaching a schema still on the path is a cycle.
    private fun Schema.nesting(): Nesting {

        val levelsBelow = IdentityHashMap<Schema, Int>()
        val onPath = Collections.newSetFromMap(IdentityHashMap<Schema, Boolean>())
        val frames = ArrayDeque<Frame>()
        fun enter(schema: Schema) {
            onPath += schema
            frames.addLast(Frame(schema, schema.applied().iterator()))
        }
        enter(this)
        while (frames.isNotEmpty()) {
            val frame = frames.last()
            if (frame.applied.hasNext()) {
                val (child, levels) = frame.applied.next()
                val below = levelsBelow[child]
                when {
                    child in onPath -> return Nesting.Cycle(location = child.location.toString())
                    below != null -> frame.deepest = maxOf(frame.deepest, levels + below)
                    else -> {
                        frame.levelsToChild = levels
                        enter(child)
                    }
                }
            } else {
                val _ = frames.removeLast()
                onPath -= frame.schema
                levelsBelow[frame.schema] = frame.deepest
                frames.lastOrNull()?.let { parent -> parent.deepest = maxOf(parent.deepest, parent.levelsToChild + frame.deepest) }
            }
        }
        return Nesting.Depth(levels = levelsBelow.getValue(this))
    }

    // The schemas this one applies, each with the levels of nesting it adds: none for combinators, conditionals and references, one for a keyword applying a schema to nested values, and one for any keyword this doesn't know, to err deep.
    private fun Schema.applied(): List<Pair<Schema, Int>> = when (this) {
        is CompositeSchema -> subschemas.map { it to 0 } +
            (propertySchemas.values + patternPropertySchemas.values + listOfNotNull(unevaluatedItemsSchema, unevaluatedPropertiesSchema)).map { it to 1 } +
            listOfNotNull(dynamicRef?.fallbackReferredSchema).map { it to 0 }
        is ReferenceSchema -> listOfNotNull(referredSchema).map { it to 0 }
        is AllOfSchema, is AnyOfSchema, is OneOfSchema, is NotSchema, is IfThenElseSchema -> subschemas().map { it to 0 }
        is DependentSchemasSchema -> dependentSchemas.values.map { it to 0 }
        else -> subschemas().map { it to 1 }
    }

    private class Frame(val schema: Schema, val applied: Iterator<Pair<Schema, Int>>) {
        var deepest = 0
        var levelsToChild = 0
    }

    private sealed interface Nesting {
        data class Cycle(val location: String) : Nesting
        data class Depth(val levels: Int) : Nesting
    }

    /** The schema refers to itself, reaching the schema at [location] again. */
    data class Cycle(val location: String) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't refer to itself, but it reaches $location again"
    }

    /** The schema nests JSON values [depth] levels deep, more than [MAXIMUM_NESTING_DEPTH]. */
    data class TooDeep(val depth: Int) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't nest values deeper than $MAXIMUM_NESTING_DEPTH levels, but it nests them $depth deep"
    }
}
