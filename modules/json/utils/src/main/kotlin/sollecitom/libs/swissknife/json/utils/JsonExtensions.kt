package sollecitom.libs.swissknife.json.utils

import kotlin.time.Instant
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import java.math.BigDecimal
import java.math.BigInteger
import java.util.*

/** The field as a [Long], or null when it's absent or null; a value that isn't a whole number within the range of [Long] is refused, naming the field. */
fun JSONObject.getLongOrNull(field: String): Long? = wholeNumberOrNull(field, Long.MIN_VALUE.toBigDecimal()..Long.MAX_VALUE.toBigDecimal(), typeName = "Long")?.toLong()
fun JSONObject.getRequiredLong(field: String): Long = getLongOrNull(field) ?: missingField(field)

// org.json truncates a decimal to an integer outside its own catch, so a value too small for that throws an ArithmeticException.
// A decimal whose magnitude is below one truncates to zero; answered first, since org.json's truncation of one like 1e-600000000 builds a power of ten for minutes.
// A number written as text longer than JsonParsing.MAX_NUMBER_LENGTH reads as absent, like any value of the wrong type: parsing it takes time growing with the square of its length.
fun JSONObject.getBigIntegerOrNull(field: String): BigInteger? = if (isNumberAsTextTooLong(field)) null else if (isMagnitudeBelowOne(field)) BigInteger.ZERO else try {
    getBigInteger(field)
} catch (_: JSONException) {
    null
} catch (_: ArithmeticException) {
    null
}

private fun JSONObject.isMagnitudeBelowOne(field: String): Boolean {

    val decimal = when (val value = opt(field)) {
        is BigDecimal -> value
        // Only a string in decimal or exponent notation can have a magnitude below one; any other is left to org.json, unparsed here.
        is String -> value.takeIf { text -> text.any { it == '.' || it == 'e' || it == 'E' } }?.toBigDecimalOrNull()
        else -> null
    } ?: return false
    return decimal.precision() - decimal.scale() <= 0
}
fun JSONObject.getRequiredBigInteger(field: String): BigInteger = getBigIntegerOrNull(field) ?: missingField(field)

fun JSONObject.getBigDecimalOrNull(field: String): BigDecimal? = if (isNumberAsTextTooLong(field)) null else try {
    getBigDecimal(field)
} catch (_: JSONException) {
    null
}
fun JSONObject.getRequiredBigDecimal(field: String): BigDecimal = getBigDecimalOrNull(field) ?: missingField(field)

fun JSONObject.getStringOrNull(field: String): String? = try {
    getString(field)
} catch (_: JSONException) {
    null
}

fun JSONObject.getJSONObjectOrNull(field: String): JSONObject? = try {
    getJSONObject(field)
} catch (_: JSONException) {
    null
}

fun JSONObject.getDoubleOrNull(field: String): Double? = try {
    getDouble(field)
} catch (_: JSONException) {
    null
}
fun JSONObject.getRequiredDouble(field: String): Double = getDoubleOrNull(field) ?: missingField(field)

/** The field as an [Int], or null when it's absent or null; a value that isn't a whole number within the range of [Int] is refused, naming the field. */
fun JSONObject.getIntOrNull(field: String): Int? = wholeNumberOrNull(field, Int.MIN_VALUE.toBigDecimal()..Int.MAX_VALUE.toBigDecimal(), typeName = "Int")?.toInt()
fun JSONObject.getRequiredInt(field: String): Int = getIntOrNull(field) ?: missingField(field)

fun JSONObject.getArrayOrNull(field: String): JSONArray? = try {
    getJSONArray(field)
} catch (_: JSONException) {
    null
}

fun JSONArray.getItem(index: Int): JSONObject? = try {
    get(index) as JSONObject
} catch (_: JSONException) {
    null
} catch (_: ClassCastException) {
    null
}

fun JSONObject.getRequiredString(key: String): String = getStringOrNull(key) ?: missingField(key)

fun JSONObject.getBooleanOrNull(key: String): Boolean? = try {
    getBoolean(key)
} catch (_: JSONException) {
    null
}
fun JSONObject.getRequiredBoolean(key: String): Boolean = getBooleanOrNull(key) ?: missingField(key)

fun JSONObject.getRequiredJSONObject(key: String): JSONObject = getJSONObjectOrNull(key) ?: missingField(key)

fun JSONObject.getRequiredJSONArray(key: String): JSONArray = getArrayOrNull(key) ?: missingField(key)

fun JSONObject.deepEquals(other: JSONObject) = toMap() == other.toMap()

fun JSONObject.deepHashCode() = toMap().hashCode()

fun JSONArray.deepEquals(other: JSONArray) = toList() == other.toList()

fun JSONArray.deepHashCode() = toList().hashCode()

fun JSONObject.putInstant(key: String, instant: Instant): JSONObject = put(key, instant.toString())

fun JSONObject.getInstantOrNull(key: String) = getStringOrNull(key)?.let(Instant.Companion::parse)
fun JSONObject.getRequiredInstant(key: String) = getInstantOrNull(key) ?: missingField(key)

fun JSONObject.getStringArrayOrNull(key: String): List<String>? = getArrayOrNull(key)?.map { it.toString() }
fun JSONObject.getRequiredStringArray(key: String): List<String> = getStringArrayOrNull(key) ?: missingField(key)

/** The field as a list of [Int], or null when it's absent; an item that isn't a JSON number is refused, naming the field, and one that isn't a whole number within the range of [Int] throws an [ArithmeticException]. */
fun JSONObject.getIntArrayOrNull(key: String): List<Int>? = getArrayOrNull(key)?.mapIndexed { index, item ->
    val value = (item as? Number)?.toBigDecimalOrNull() ?: throw IllegalArgumentException("Item $index of JSON field '$key' is not a number")
    value.intValueExact()
}
fun JSONObject.getRequiredIntArray(key: String): List<Int> = getIntArrayOrNull(key) ?: missingField(key)

fun JSONObject.putBytesAsHexString(fieldName: String, bytes: ByteArray?): JSONObject = put(fieldName, bytes?.let(HexFormat.of()::formatHex))
fun JSONObject.putBytesAsBase64String(fieldName: String, bytes: ByteArray?): JSONObject = put(fieldName, bytes?.let { Base64.getEncoder().encodeToString(it) })

fun JSONObject.getBytesFromBase64StringOrNull(key: String): ByteArray? = getStringOrNull(key)?.let { Base64.getDecoder().decode(it) }
fun JSONObject.getBytesFromBase64String(key: String): ByteArray = getBytesFromBase64StringOrNull(key) ?: missingField(key)

fun JSONObject.getBytesFromHexStringOrNull(key: String): ByteArray? = getStringOrNull(key)?.let(HexFormat.of()::parseHex)
fun JSONObject.getBytesFromHexString(key: String): ByteArray = getBytesFromHexStringOrNull(key) ?: missingField(key)

// Only a JSON number is read, never text: building a number from text takes time growing with the square of its length (about 20 s for a million digits).
// The range is checked first: comparing magnitudes reads only the exponents, so a value like 1e1000000000 is refused without being expanded.
private fun JSONObject.wholeNumberOrNull(field: String, range: ClosedRange<BigDecimal>, typeName: String): BigDecimal? {

    if (isNull(field)) return null
    val value = (opt(field) as? Number)?.toBigDecimalOrNull()
    require(value != null && value in range && (value.signum() == 0 || value.scale() <= 0 || value.stripTrailingZeros().scale() <= 0)) { "JSON field '$field' is not a whole number within the range of $typeName" }
    return value
}

// A JSON number as org.json holds it, converted without going through text; a non-finite double has no value.
private fun Number.toBigDecimalOrNull(): BigDecimal? = when (this) {
    is BigDecimal -> this
    is BigInteger -> BigDecimal(this)
    is Long, is Int, is Short, is Byte -> BigDecimal.valueOf(toLong())
    is Double, is Float -> toDouble().takeIf(Double::isFinite)?.let(BigDecimal::valueOf)
    else -> null
}

// The same bound JSON parsing puts on a number, so a number written as text reads only if it could have been sent as a number.
private fun JSONObject.isNumberAsTextTooLong(field: String): Boolean = (opt(field) as? String)?.let { it.length > JsonParsing.MAX_NUMBER_LENGTH } ?: false

private fun missingField(key: String): Nothing = error("Required JSON field '$key' is missing or null")
