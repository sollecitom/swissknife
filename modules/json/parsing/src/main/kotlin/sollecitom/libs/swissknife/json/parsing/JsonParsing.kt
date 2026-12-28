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

    /** The text wasn't standard JSON of the expected kind, for the [reason] given. */
    class Malformed(val reason: String) : JsonParsing<Nothing> {

        override fun toString() = reason
    }

    companion object {
        /** How deeply objects and arrays may nest before parsing refuses the text. */
        const val MAX_NESTING_DEPTH = 512
        /** The most characters a number may have. */
        const val MAX_NUMBER_LENGTH = 1_000
        /** The most characters a string may have, beyond any message sent or accepted. */
        const val MAX_STRING_LENGTH = 10 * 1024 * 1024
    }
}

/**
 * Parses [text] as one JSON object, as RFC 8259 defines JSON, refusing anything else with a [JSONException].
 * It refuses content after the object, comments, single quotes, unquoted names or values, trailing commas, numbers in other notations (`0x1F`, `01`, `1.0f`), raw control characters, escapes the standard doesn't define, duplicate names, lone surrogates (as I-JSON does), nesting deeper than [JsonParsing.MAX_NESTING_DEPTH], and numbers or strings over [JsonParsing.MAX_NUMBER_LENGTH] or [JsonParsing.MAX_STRING_LENGTH] characters.
 * A refusal's message names what was wrong and where, never the text itself.
 */
companion fun JSONObject.parse(text: String): JSONObject = JSONObject(text.standardJsonValue(wholeText = true), strictly)

/** Parses [bytes] as one JSON object in UTF-8, refusing anything [JSONObject.parse] refuses for text, and bytes that aren't UTF-8. */
companion fun JSONObject.parse(bytes: ByteArray): JSONObject = parse(bytes.decodedAsUtf8())

/** Parses [text] as one JSON array, refusing anything [JSONObject.parse] refuses for an object. */
companion fun JSONArray.parse(text: String): JSONArray = JSONArray(text.standardJsonValue(wholeText = true), strictly)

/** Parses [bytes] as one JSON array in UTF-8, refusing anything [JSONArray.parse] refuses for text, and bytes that aren't UTF-8. */
companion fun JSONArray.parse(bytes: ByteArray): JSONArray = parse(bytes.decodedAsUtf8())

/** Parses the JSON object [text] starts with, as strictly as [JSONObject.parse], ignoring whatever follows it. */
companion fun JSONObject.parseLeadingValue(text: String): JSONObject = JSONObject(text.standardJsonValue(wholeText = false), strictly)

/** Parses [text] as one JSON object, as [JSONObject.parse] does, telling whether it was one. */
companion fun JSONObject.attemptToParse(text: String): JsonParsing<JSONObject> = parsing { JSONObject.parse(text) }

/** Parses [text] as one JSON array, as [JSONArray.parse] does, telling whether it was one. */
@JvmName("attemptToParseArray")
companion fun JSONArray.attemptToParse(text: String): JsonParsing<JSONArray> = parsing { JSONArray.parse(text) }

private val strictly = JSONParserConfiguration().withStrictMode()

// Jackson checks the text against the standard, since org.json's strict mode still accepts Java's number notations, raw control characters and unbounded nesting.
private val standardJson: JsonFactory = JsonReadFeature.entries.fold(JsonFactory.builder()) { builder, allowance -> builder.disable(allowance) }
    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
    .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
    .streamReadConstraints(standardJsonConstraints())
    .build()

private fun standardJsonConstraints() = StreamReadConstraints.builder().maxNestingDepth(JsonParsing.MAX_NESTING_DEPTH).maxNumberLength(JsonParsing.MAX_NUMBER_LENGTH).maxStringLength(JsonParsing.MAX_STRING_LENGTH).build()

private inline fun <VALUE : Any> parsing(parse: () -> VALUE): JsonParsing<VALUE> = try {
    JsonParsing.Parsed(parse())
} catch (malformed: JSONException) {
    JsonParsing.Malformed(malformed.message ?: "not standard JSON")
}

/* The text of the JSON value this text starts with, once checked against the standard. With [wholeText], nothing but whitespace may follow it. */
private fun String.standardJsonValue(wholeText: Boolean): String = try {
    standardJson.createParser(ObjectReadContext.empty(), this).use { parser -> checkedValueText(parser, wholeText) }
} catch (refused: JacksonException) {
    throw notStandardJson(refused)
}

private fun String.checkedValueText(parser: JsonParser, wholeText: Boolean): String {

    parser.checkValue()
    val end = parser.currentLocation().charOffset.toInt()
    if (wholeText && parser.nextToken() != null) { throw notStandardJson("content follows the JSON value", parser) }
    return if (wholeText) this else substring(0, end)
}

private fun JsonParser.checkValue() {

    var depth = 0
    do {
        val token = nextToken() ?: throw notStandardJson("the text holds no JSON value", this)
        when {
            token.isStructStart -> depth++
            token.isStructEnd -> depth--
            token == JsonToken.PROPERTY_NAME || token == JsonToken.VALUE_STRING -> checkNoLoneSurrogates()
        }
    } while (depth > 0)
}

private fun JsonParser.checkNoLoneSurrogates() {

    val text = string
    if (text.indices.any(text::hasLoneSurrogateAt)) { throw notStandardJson("a string holds a lone surrogate", this) }
}

private fun String.hasLoneSurrogateAt(index: Int): Boolean {

    val character = this[index]
    return when {
        character.isHighSurrogate() -> getOrNull(index + 1)?.isLowSurrogate() != true
        character.isLowSurrogate() -> getOrNull(index - 1)?.isHighSurrogate() != true
        else -> false
    }
}

private fun ByteArray.decodedAsUtf8(): String = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (invalid: CharacterCodingException) {
    throw JSONException("not standard JSON: the bytes aren't UTF-8", invalid)
}

private fun notStandardJson(refused: JacksonException) = JSONException("not standard JSON: ${refused.originalMessage} ${refused.location.positionDescription()}", refused)

private fun notStandardJson(reason: String, parser: JsonParser) = JSONException("not standard JSON: $reason ${parser.currentLocation().positionDescription()}")

private fun TokenStreamLocation?.positionDescription() = this?.let { "at line $lineNr, column $columnNr" } ?: "at an unknown position"
