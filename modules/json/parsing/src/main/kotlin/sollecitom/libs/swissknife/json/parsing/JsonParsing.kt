package sollecitom.libs.swissknife.json.parsing

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONParserConfiguration
import tools.jackson.core.JacksonException
import tools.jackson.core.JsonParser
import tools.jackson.core.JsonToken
import tools.jackson.core.ObjectReadContext
import tools.jackson.core.StreamReadConstraints
import tools.jackson.core.StreamReadFeature
import tools.jackson.core.TokenStreamLocation
import tools.jackson.core.exc.StreamConstraintsException
import tools.jackson.core.exc.UnexpectedEndOfInputException
import tools.jackson.core.json.JsonFactory
import tools.jackson.core.json.JsonReadFeature
import java.nio.charset.CharacterCodingException

/**
 * The outcome of parsing text that may or may not be JSON, for code that branches on which it is.
 * Code that can only refuse, such as a framework hook, calls the throwing `parse` factories instead.
 */
sealed interface JsonParsing<out VALUE : Any> {

    /** The text was standard JSON of the expected kind. */
    class Parsed<out VALUE : Any>(val value: VALUE) : JsonParsing<VALUE>

    /** The text wasn't standard JSON of the expected kind: [kind] says how, for code that branches on it, and [reason] describes it, never repeating the text. */
    class Malformed(val kind: Kind, val reason: String) : JsonParsing<Nothing> {

        override fun toString() = reason

        /** How the text fell short. A later version may add kinds: a `when` over them without an `else` then stops compiling, which is the signal to decide what the new kind means. */
        sealed interface Kind {

            /** The bytes aren't UTF-8. */
            data object NotUtf8 : Kind

            /** The text breaks the JSON grammar: content after the value, comments, single quotes, unquoted names or values, trailing commas, numbers in other notations, raw control characters, undefined escapes, or no value at all. */
            data object NotJson : Kind

            /** The text is JSON, but over a limit: nesting, a string's or a number's length, or an exponent. */
            data object LimitExceeded : Kind

            /** The text is JSON this parser refuses on policy: a repeated name or a lone surrogate. */
            data object RefusedByPolicy : Kind

            /** The text is JSON, but its value isn't an object. */
            data object NotAnObject : Kind

            /** The text is JSON, but its value isn't an array. */
            data object NotAnArray : Kind
        }
    }

    companion object {
        /** How deeply objects and arrays may nest before parsing refuses the text. */
        const val MAX_NESTING_DEPTH = 512
        /** The most characters a number may have. */
        const val MAX_NUMBER_LENGTH = 1_000
        /** The most characters a string may have, beyond any message sent or accepted. */
        const val MAX_STRING_LENGTH = 10 * 1024 * 1024
        /** The largest power of ten a number's exponent may write, either way: every finite double (about 1.8e308 down to 4.9e-324) and every long still has a written form. */
        const val MAX_EXPONENT_MAGNITUDE = 1_000
    }
}

/**
 * Parses [text] as one JSON object, as RFC 8259 defines JSON, refusing anything else with a [JSONException].
 * One leading byte order mark (U+FEFF) is ignored, as RFC 8259 lets a parser do, in every form, text and bytes alike; a second one is text, and not JSON.
 * It refuses content after the object, comments, single quotes, unquoted names or values, trailing commas, numbers in other notations (`0x1F`, `01`, `1.0f`), raw control characters, escapes the standard doesn't define, duplicate names, lone surrogates (as I-JSON does), nesting deeper than [JsonParsing.MAX_NESTING_DEPTH], numbers or strings over [JsonParsing.MAX_NUMBER_LENGTH] or [JsonParsing.MAX_STRING_LENGTH] characters, and exponents beyond [JsonParsing.MAX_EXPONENT_MAGNITUDE].
 * A refusal's message gives a fixed description of what kind of thing was wrong and where, never any of the text itself, and carries no cause that could.
 */
companion fun JSONObject.parse(text: String): JSONObject = text.standardJsonValue(wholeText = true).asJsonObject()

/** Parses [bytes] as one JSON object in UTF-8, ignoring one leading byte order mark as the text form does, refusing anything [JSONObject.parse] refuses for text, and bytes that aren't UTF-8. */
companion fun JSONObject.parse(bytes: ByteArray): JSONObject = parse(bytes.decodedAsUtf8())

/** Parses [text] as one JSON array, ignoring one leading byte order mark and refusing anything [JSONObject.parse] refuses for an object. */
companion fun JSONArray.parse(text: String): JSONArray = text.standardJsonValue(wholeText = true).asJsonArray()

/** Parses [bytes] as one JSON array in UTF-8, ignoring one leading byte order mark as the text form does, refusing anything [JSONArray.parse] refuses for text, and bytes that aren't UTF-8. */
companion fun JSONArray.parse(bytes: ByteArray): JSONArray = parse(bytes.decodedAsUtf8())

/** Parses the JSON object [text] starts with, after one leading byte order mark if there is one, as strictly as [JSONObject.parse], ignoring whatever follows it. */
companion fun JSONObject.parseLeadingValue(text: String): JSONObject = text.standardJsonValue(wholeText = false).asJsonObject()

/** Parses [text] as one JSON object, as [JSONObject.parse] does, telling whether it was one. The runtime's fatal failures, such as a [StackOverflowError], pass through. */
companion fun JSONObject.attemptToParse(text: String): JsonParsing<JSONObject> = parsing { JSONObject.parse(text) }

/** Parses [bytes] as one JSON object in UTF-8, as [JSONObject.parse] does for bytes, telling whether they were one. The runtime's fatal failures, such as a [StackOverflowError], pass through. */
companion fun JSONObject.attemptToParse(bytes: ByteArray): JsonParsing<JSONObject> = parsing { JSONObject.parse(bytes) }

/** Parses [text] as one JSON array, as [JSONArray.parse] does, telling whether it was one. The runtime's fatal failures, such as a [StackOverflowError], pass through. */
@JvmName("attemptToParseArray")
companion fun JSONArray.attemptToParse(text: String): JsonParsing<JSONArray> = parsing { JSONArray.parse(text) }

private val strictly = JSONParserConfiguration().withStrictMode()
private const val BYTE_ORDER_MARK = "\uFEFF"
private val maxExponentMagnitude = JsonParsing.MAX_EXPONENT_MAGNITUDE.toBigInteger()

/* A refusal that knows its kind. It's still a JSONException, so the throwing factories' callers see no change. */
private class MalformedJson(val kind: JsonParsing.Malformed.Kind, message: String, cause: Throwable? = null) : JSONException(message, cause)

// The text is standard JSON by now, so org.json can only find the wrong kind of value; its own message is replaced, as some of its messages repeat the text.
private fun String.asJsonObject(): JSONObject = try {
    JSONObject(this, strictly)
} catch (refused: JSONException) {
    refused.rethrowStackOverflow()
    throw MalformedJson(JsonParsing.Malformed.Kind.NotAnObject, "not standard JSON of the expected kind: the value isn't an object")
}

private fun String.asJsonArray(): JSONArray = try {
    JSONArray(this, strictly)
} catch (refused: JSONException) {
    refused.rethrowStackOverflow()
    throw MalformedJson(JsonParsing.Malformed.Kind.NotAnArray, "not standard JSON of the expected kind: the value isn't an array")
}

/*
 * org.json turns a stack overflow while it recurses into a JSONException ("depth too large"). The text is valid JSON within the nesting limit, so a thread with more stack reads it:
 * the overflow is the runtime's failure, not the text's, and it's thrown again as itself, so it takes the fatal path any other stack overflow takes.
 */
internal fun JSONException.rethrowStackOverflow() {

    val overflow = generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSES).filterIsInstance<StackOverflowError>().firstOrNull() ?: return
    throw overflow
}

private const val MAX_CAUSES = 16

// Jackson checks the text against the standard, since org.json's strict mode still accepts Java's number notations, raw control characters and unbounded nesting.
private val standardJson: JsonFactory = JsonReadFeature.entries.fold(JsonFactory.builder()) { builder, allowance -> builder.disable(allowance) }
    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
    .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
    .streamReadConstraints(standardJsonConstraints())
    .build()

private fun standardJsonConstraints() = StreamReadConstraints.builder().maxNestingDepth(JsonParsing.MAX_NESTING_DEPTH).maxNumberLength(JsonParsing.MAX_NUMBER_LENGTH).maxStringLength(JsonParsing.MAX_STRING_LENGTH).build()

private inline fun <VALUE : Any> parsing(parse: () -> VALUE): JsonParsing<VALUE> = try {
    JsonParsing.Parsed(parse())
} catch (malformed: MalformedJson) {
    JsonParsing.Malformed(malformed.kind, malformed.message ?: "not standard JSON")
}

/*
 * The text of the JSON value this text starts with, once checked against the standard. With [wholeText], nothing but whitespace may follow it.
 * One leading byte order mark is dropped first, as RFC 8259 lets a parser do; a second one is text, and not JSON. Every form, text and bytes, comes through here, so they agree.
 */
private fun String.standardJsonValue(wholeText: Boolean): String = removePrefix(BYTE_ORDER_MARK).let { text ->
    try {
        standardJson.createParser(ObjectReadContext.empty(), text).use { parser -> text.checkedValueText(parser, wholeText) }
    } catch (refused: JacksonException) {
        throw notStandardJson(refused)
    }
}

private fun String.checkedValueText(parser: JsonParser, wholeText: Boolean): String {

    parser.checkValue()
    val end = parser.currentLocation().charOffset.toInt()
    if (wholeText && parser.nextToken() != null) { throw notStandardJson(JsonParsing.Malformed.Kind.NotJson, "content follows the JSON value", parser) }
    return if (wholeText) this else substring(0, end)
}

private fun JsonParser.checkValue() {

    var depth = 0
    do {
        val token = nextToken() ?: throw notStandardJson(JsonParsing.Malformed.Kind.NotJson, "the text holds no JSON value", this)
        when {
            token.isStructStart -> depth++
            token.isStructEnd -> depth--
            token == JsonToken.PROPERTY_NAME || token == JsonToken.VALUE_STRING -> checkNoLoneSurrogates()
            token == JsonToken.VALUE_NUMBER_FLOAT -> checkExponentWithinBounds()
        }
    } while (depth > 0)
}

private fun JsonParser.checkNoLoneSurrogates() {

    val text = string
    if (text.indices.any(text::hasLoneSurrogateAt)) { throw notStandardJson(JsonParsing.Malformed.Kind.RefusedByPolicy, "a string holds a lone surrogate", this) }
}

private fun JsonParser.checkExponentWithinBounds() {

    val exponentMagnitude = string.lowercase().substringAfter('e', missingDelimiterValue = "0").toBigInteger().abs()
    if (exponentMagnitude > maxExponentMagnitude) { throw notStandardJson(JsonParsing.Malformed.Kind.LimitExceeded, "a number's exponent is beyond ${JsonParsing.MAX_EXPONENT_MAGNITUDE}", this) }
}

private fun String.hasLoneSurrogateAt(index: Int): Boolean {

    val character = this[index]
    return when {
        character.isHighSurrogate() -> getOrNull(index + 1)?.isLowSurrogate() != true
        character.isLowSurrogate() -> getOrNull(index - 1)?.isHighSurrogate() != true
        else -> false
    }
}

// A leading byte order mark is kept here and dropped with the text form's, so the two forms drop exactly one between them.
private fun ByteArray.decodedAsUtf8(): String = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (invalid: CharacterCodingException) {
    throw MalformedJson(JsonParsing.Malformed.Kind.NotUtf8, "not standard JSON: the bytes aren't UTF-8", invalid)
}

// Jackson's own message can repeat the text (a token, a duplicate name), so only the kind of refusal and its position are kept, and Jackson's exception isn't attached as a cause.
private fun notStandardJson(refused: JacksonException): MalformedJson {

    val (kind, description) = refused.kindAndDescription()
    return MalformedJson(kind, "not standard JSON: $description ${refused.location.positionDescription()}")
}

private fun JacksonException.kindAndDescription(): Pair<JsonParsing.Malformed.Kind, String> = when {
    this is UnexpectedEndOfInputException -> JsonParsing.Malformed.Kind.NotJson to "the text ends inside a JSON value"
    this is StreamConstraintsException -> JsonParsing.Malformed.Kind.LimitExceeded to "a number, string, name or nesting is over its limit"
    isDuplicateName() -> JsonParsing.Malformed.Kind.RefusedByPolicy to "an object repeats a name"
    else -> JsonParsing.Malformed.Kind.NotJson to "the text breaks the JSON grammar"
}

// Jackson reports a duplicate name with no exception type of its own, only this fixed start of its message, which the tests pin.
private fun JacksonException.isDuplicateName() = originalMessage.orEmpty().startsWith("Duplicate Object property")

private fun notStandardJson(kind: JsonParsing.Malformed.Kind, reason: String, parser: JsonParser) = MalformedJson(kind, "not standard JSON: $reason ${parser.currentLocation().positionDescription()}")

private fun TokenStreamLocation?.positionDescription() = this?.let { "at line $lineNr, column $columnNr" } ?: "at an unknown position"
