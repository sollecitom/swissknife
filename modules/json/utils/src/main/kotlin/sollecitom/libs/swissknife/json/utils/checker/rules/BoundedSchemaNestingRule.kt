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
 * Refuses a schema that refers to itself, directly or through others (a `$ref` cycle), that uses `$dynamicRef` or `$dynamicAnchor`, or whose deepest path applies schemas to nested values more than [MAXIMUM_NESTING_DEPTH] levels deep or takes more than [MAXIMUM_PATH_LENGTH] steps, or which has more than [MAXIMUM_PATHS] paths down it, following every `$ref` the schema resolved, in other files too.
 * Validation recurses once for each schema it applies on the way down, several stack frames a step, and a stack overflow while reading a request halts the process; a schema passing this rule bounds that recursion by itself, so the headroom on a request thread's stack is checked rather than measured on today's schemas.
 * A level is a keyword applying a schema to a nested value (`properties`, `patternProperties`, `additionalProperties`, `items`, `prefixItems`, `contains`, `propertyNames`, `unevaluatedItems`, `unevaluatedProperties`); combinators, conditionals and references apply theirs at the same level, but every one of them is a step.
 * A `$dynamicRef` resolves through the dynamic scope while validating, which this can't follow, so it's refused, with the `$dynamicAnchor` it would resolve to; no workspace schema uses either.
 * It walks the resolved schema without recursing, so a deep or cyclic schema can't overflow the stack while it's checked.
 */
data object BoundedSchemaNestingRule : ComplianceRule<JsonSchema> {

    /** The most levels of nested values a schema may apply to (an object schema with a string property applies to one): the depth [JsonSchema.validate] accepts. */
    const val MAXIMUM_NESTING_DEPTH = JsonSchema.MAX_VALIDATED_NESTING_DEPTH

    /**
     * The most steps (each schema a schema applies: a keyword's, a combinator's, a reference's target) on any path down a schema.
     * A chain of 100 `allOf`s validated within a 512 KiB stack and one of 300 overflowed it, at two steps a link, so this leaves the same margin as [MAXIMUM_NESTING_DEPTH] does for value levels; the workspace's deepest schemas take about 46.
     */
    const val MAXIMUM_PATH_LENGTH = 64

    /**
     * The most paths down a schema, from it to each schema it applies that applies none: validation can take each of them, so their number bounds the work it does on one value, which grows exponentially with branches on every level otherwise (a `oneOf` of 4 on each of 12 levels took 3.2 seconds to validate `{}`; 531,441 paths took 338 ms).
     * It doesn't bound the work on a body: json-sKema validates each element of an array, or each property, once per path reaching the keyword that applies a schema to it, so that work is the paths multiplied by the elements.
     * The workspace's broadest schemas have about 1,300, and validating 10,000 takes milliseconds.
     */
    const val MAXIMUM_PATHS = 10_000L

    override fun invoke(target: JsonSchema): ComplianceRule.Result<JsonSchema> {

        val violation = when (val nesting = target.value.nesting()) {
            is Nesting.Cycle -> Cycle(location = nesting.location)
            is Nesting.DynamicReference -> DynamicReference(location = nesting.location)
            is Nesting.Depth -> when {
                nesting.levels > MAXIMUM_NESTING_DEPTH -> TooDeep(depth = nesting.levels)
                nesting.steps > MAXIMUM_PATH_LENGTH -> TooLong(steps = nesting.steps)
                nesting.paths > MAXIMUM_PATHS -> TooBroad(paths = nesting.paths)
                else -> null
            }
        }
        return ComplianceRule.Result.withViolationOrNull(violation)
    }

    // A depth-first walk with an explicit stack: the levels and steps below each schema are remembered once it's done, so a schema many others refer to is walked once, and reaching a schema still on the path is a cycle.
    private fun Schema.nesting(): Nesting {

        val below = IdentityHashMap<Schema, Below>()
        val onPath = Collections.newSetFromMap(IdentityHashMap<Schema, Boolean>())
        val frames = ArrayDeque<Frame>()
        fun enter(schema: Schema): Nesting? {
            if (schema is CompositeSchema && (schema.dynamicRef != null || schema.dynamicAnchor != null)) return Nesting.DynamicReference(location = schema.location.toString())
            onPath += schema
            frames.addLast(Frame(schema, schema.applied().iterator()))
            return null
        }
        enter(this)?.let { return it }
        while (frames.isNotEmpty()) {
            val frame = frames.last()
            if (frame.applied.hasNext()) {
                val (child, levels) = frame.applied.next()
                val known = below[child]
                when {
                    child in onPath -> return Nesting.Cycle(location = child.location.toString())
                    known != null -> frame.add(levels, known)
                    else -> {
                        frame.levelsToChild = levels
                        enter(child)?.let { return it }
                    }
                }
            } else {
                val _ = frames.removeLast()
                onPath -= frame.schema
                val done = Below(levels = frame.levels, steps = frame.steps, paths = frame.paths.coerceAtLeast(1))
                below[frame.schema] = done
                frames.lastOrNull()?.let { parent -> parent.add(parent.levelsToChild, done) }
            }
        }
        return below.getValue(this).let { Nesting.Depth(levels = it.levels, steps = it.steps, paths = it.paths) }
    }

    // The schemas this one applies, each with the levels of nesting it adds: none for combinators, conditionals and references, one for a keyword applying a schema to nested values, and one for any keyword this doesn't know, to err deep. Each is one step.
    // json-sKema keeps a composite's unevaluatedItems and unevaluatedProperties in fields of their own, outside its subschemas: each is reached through its keyword's schema, which counts its level.
    private fun Schema.applied(): List<Pair<Schema, Int>> = when (this) {
        is CompositeSchema -> subschemas.map { it to 0 } + listOfNotNull(unevaluatedItemsSchema, unevaluatedPropertiesSchema).map { it to 0 } + (propertySchemas.values + patternPropertySchemas.values).map { it to 1 }
        is ReferenceSchema -> listOfNotNull(referredSchema).map { it to 0 }
        is AllOfSchema, is AnyOfSchema, is OneOfSchema, is NotSchema, is IfThenElseSchema -> subschemas().map { it to 0 }
        is DependentSchemasSchema -> dependentSchemas.values.map { it to 0 }
        else -> subschemas().map { it to 1 }
    }

    private data class Below(val levels: Int, val steps: Int, val paths: Long)

    private class Frame(val schema: Schema, val applied: Iterator<Pair<Schema, Int>>) {
        var levels = 0
        var steps = 0
        var levelsToChild = 0
        var paths = 0L

        // Paths add up across children, and saturate just past the cap, so a schema with exponentially many can't overflow the count.
        fun add(levelsToChild: Int, child: Below) {
            levels = maxOf(levels, levelsToChild + child.levels)
            steps = maxOf(steps, 1 + child.steps)
            paths = minOf(paths + child.paths, MAXIMUM_PATHS + 1)
        }
    }

    private sealed interface Nesting {
        data class Cycle(val location: String) : Nesting
        data class DynamicReference(val location: String) : Nesting
        data class Depth(val levels: Int, val steps: Int, val paths: Long) : Nesting
    }

    /** The schema uses `$dynamicRef` or `$dynamicAnchor`, at [location], which resolve while validating, where this rule can't follow them. */
    data class DynamicReference(val location: String) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't use \$dynamicRef or \$dynamicAnchor, but it does at $location"
    }

    /** The schema has [paths] paths down it, more than [MAXIMUM_PATHS] (counted up to just past the cap). */
    data class TooBroad(val paths: Long) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't have more than $MAXIMUM_PATHS paths down it, but it has $paths or more"
    }

    /** The schema's deepest path takes [steps] steps, more than [MAXIMUM_PATH_LENGTH]. */
    data class TooLong(val steps: Int) : ComplianceRule.Result.Violation<JsonSchema> {

        override val message = "JSON schema shouldn't take more than $MAXIMUM_PATH_LENGTH steps down any path, but it takes $steps"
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
