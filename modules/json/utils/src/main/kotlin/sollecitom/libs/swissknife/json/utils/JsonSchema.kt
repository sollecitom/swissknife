package sollecitom.libs.swissknife.json.utils

import com.github.erosb.jsonsKema.*
import org.json.JSONArray
import org.json.JSONObject
import com.github.erosb.jsonsKema.ValidationFailure as SkemaValidationFailure

/** A parsed JSON Schema that supports validation and property introspection. */
data class JsonSchema(internal val value: Schema, internal val source: JSONObject? = null) {

    val description: String get() = source?.toString() ?: value.toString()

    val location: String get() = value.location.getLocation()

    val isAPureUnionType: Boolean get() = properties.isEmpty() && value.subschemas().filterIsInstance<OneOfSchema>().singleOrNull() != null

    val requiredPropertyNames: Set<String> by lazy {
        value.subschemas().filterIsInstance<RequiredSchema>().singleOrNull()?.requiredProperties?.toSet() ?: emptySet()
    }

    val propertyNames: Set<String> by lazy {
        properties.map { it.name }.toSet()
    }

    val properties: Set<Property> by lazy {
        val schema = value as? CompositeSchema ?: return@lazy emptySet()
        schema.propertySchemas.map { (fieldName, fieldSchema) -> Property(fieldName, JsonSchema(fieldSchema)) }.toSet()
    }

    val declaresAdditionalProperties: Boolean by lazy { value.subschemas().any { it is AdditionalPropertiesSchema } }

    val allowsAdditionalProperties: Boolean? by lazy {
        value.subschemas().filterIsInstance<AdditionalPropertiesSchema>().singleOrNull()?.subschema?.let { if (it is TrueSchema) true else if (it is FalseSchema) false else null }
    }

    val objectSchemas: List<Pair<List<String>, JsonSchema>> by lazy { listOf(emptyList<String>() to this) + nestedObjectSchemas(emptyList()) }

    private fun nestedObjectSchemas(path: List<String>): List<Pair<List<String>, JsonSchema>> = buildList {
        properties.forEach { property ->
            val propertyPath = path + property.name
            if (property.schema.isObject) add(propertyPath to property.schema)
            addAll(property.schema.nestedObjectSchemas(propertyPath))
        }
        items?.let { items ->
            val itemsPath = path + ITEMS_PATH_SEGMENT
            if (items.isObject) add(itemsPath to items)
            addAll(items.nestedObjectSchemas(itemsPath))
        }
    }

    private val isObject: Boolean get() = properties.isNotEmpty() || declaredTypes.contains(OBJECT_TYPE)

    private val declaredTypes: Set<String> get() = value.subschemas().flatMap { subschema ->
        when (subschema) {
            is TypeSchema -> listOf(subschema.type.value)
            is MultiTypeSchema -> subschema.types.elements.filterIsInstance<IJsonString>().map { it.value }
            else -> emptyList()
        }
    }.toSet()

    private val items: JsonSchema? get() = value.subschemas().filterIsInstance<ItemsSchema>().singleOrNull()?.itemsSchema?.let(::JsonSchema)

    /**
     * The way [json] fails this schema, or null if it complies; JSON nested deeper than [maxNestingDepth] is refused with an [IllegalArgumentException] before it's validated.
     * Raising [maxNestingDepth] above [DEFAULT_MAX_VALIDATED_NESTING_DEPTH] costs stack: validation takes several frames for each level (against a self-referring schema, about 100 levels overflowed a 512 KiB stack, and a stack overflow while reading a request halts the process), so a caller raising it gives the threads that validate the stack it needs (`-Xss`) and checks its schemas against the same depth with [sollecitom.libs.swissknife.json.utils.checker.rules.BoundedSchemaNestingRule].
     */
    fun validate(json: JSONObject, parentPath: List<String> = emptyList(), maxNestingDepth: Int = DEFAULT_MAX_VALIDATED_NESTING_DEPTH): ValidationFailure? = value.validate(json.withinNestingDepth(maxNestingDepth))?.adapted(parentPath)

    /**
     * The way [json] fails this schema, or null if it complies; JSON nested deeper than [maxNestingDepth] is refused with an [IllegalArgumentException] before it's validated.
     * Raising [maxNestingDepth] above [DEFAULT_MAX_VALIDATED_NESTING_DEPTH] costs stack, as it does for a [JSONObject].
     */
    fun validate(json: JSONArray, parentPath: List<String> = emptyList(), maxNestingDepth: Int = DEFAULT_MAX_VALIDATED_NESTING_DEPTH): ValidationFailure? = value.validate(json.withinNestingDepth(maxNestingDepth))?.adapted(parentPath)

    fun validate(json: String, parentPath: List<String> = emptyList()): ValidationFailure? = value.validate(json)?.adapted(parentPath)

    fun validate(json: Number, parentPath: List<String> = emptyList()): ValidationFailure? = value.validate(json)?.adapted(parentPath)

    fun validate(json: Boolean, parentPath: List<String> = emptyList()): ValidationFailure? = value.validate(json)?.adapted(parentPath)

    private fun Schema.validate(json: Any) = JSONObject.valueToString(json).let(::JsonParser).parse().let(Validator.forSchema(this)::validate)

    private fun SkemaValidationFailure.adapted(parentPath: List<String>) = ValidationFailure(this, parentPath)

    data class ValidationFailure(private val failure: SkemaValidationFailure, private val parentPath: List<String>) {

        val message: String get() = failure.toString()
        val location: String get() = failure.instance.location.getLocation()
        private val path: List<String> get() = failure.schema.location.pointer.segments
        private val fullPath = parentPath + "schema" + path
        val fullPathAsString = fullPath.joinToString(separator = ".")
    }

    data class Property(val name: String, val schema: JsonSchema)

    companion object {
        /**
         * How deeply objects and arrays may nest in JSON this validates, unless its caller says otherwise. Validation recurses with the JSON's depth wherever the schema applies to nested values (a schema referring to itself does at every level),
         * several frames a level, so JSON parsing's own limit of 512 is too deep for a request thread's stack; a stack overflow while reading a request halts the process.
         * On a 512 KiB stack, validation against a self-referring schema overflowed at about 100 levels, less after an earlier overflow, so this leaves room for the request path's own frames and for the JIT's state; the deepest nesting a schema in the workspace allows is 12.
         */
        const val DEFAULT_MAX_VALIDATED_NESTING_DEPTH = 32
        const val ITEMS_PATH_SEGMENT = "[]"
        private const val OBJECT_TYPE = "object"
    }
}

// Measures the nesting without recursing, so measuring JSON too deep to validate can't overflow the stack either.
private fun <JSON : Any> JSON.withinNestingDepth(maxNestingDepth: Int): JSON = apply {

    val pending = ArrayDeque<Pair<Any?, Int>>().apply { addLast(this@withinNestingDepth to 1) }
    while (pending.isNotEmpty()) {
        val (value, depth) = pending.removeLast()
        val children = when (value) {
            is JSONObject -> value.keySet().map(value::opt)
            is JSONArray -> (0 until value.length()).map(value::opt)
            else -> continue
        }
        require(depth <= maxNestingDepth) { "JSON nested deeper than $maxNestingDepth isn't validated" }
        children.forEach { child -> pending.addLast(child to depth + 1) }
    }
}
