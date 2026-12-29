package sollecitom.libs.swissknife.json.utils

import kotlin.time.Instant
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.util.*

fun JSONObject.getLongOrNull(field: String): Long? = optBigDecimal(field, null)?.longValueExact()
fun JSONObject.getRequiredLong(field: String): Long = getLongOrNull(field) ?: missingField(field)

// org.json truncates a decimal to an integer outside its own catch, so a value too small for that throws an ArithmeticException.
fun JSONObject.getBigIntegerOrNull(field: String): BigInteger? = try {
    getBigInteger(field)
} catch (_: JSONException) {
    null
} catch (_: ArithmeticException) {
    null
}
fun JSONObject.getRequiredBigInteger(field: String): BigInteger = getBigIntegerOrNull(field) ?: missingField(field)

fun JSONObject.getBigDecimalOrNull(field: String): BigDecimal? = try {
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

fun JSONObject.getIntOrNull(field: String): Int? = optBigDecimal(field, null)?.intValueExact()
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

fun JSONObject.getIntArrayOrNull(key: String): List<Int>? = getArrayOrNull(key)?.map { BigDecimal(it.toString()).intValueExact() }
fun JSONObject.getRequiredIntArray(key: String): List<Int> = getIntArrayOrNull(key) ?: missingField(key)

fun JSONObject.putBytesAsHexString(fieldName: String, bytes: ByteArray?): JSONObject = put(fieldName, bytes?.let(HexFormat.of()::formatHex))
fun JSONObject.putBytesAsBase64String(fieldName: String, bytes: ByteArray?): JSONObject = put(fieldName, bytes?.let { Base64.getEncoder().encodeToString(it) })

fun JSONObject.getBytesFromBase64StringOrNull(key: String): ByteArray? = getStringOrNull(key)?.let { Base64.getDecoder().decode(it) }
fun JSONObject.getBytesFromBase64String(key: String): ByteArray = getBytesFromBase64StringOrNull(key) ?: missingField(key)

fun JSONObject.getBytesFromHexStringOrNull(key: String): ByteArray? = getStringOrNull(key)?.let(HexFormat.of()::parseHex)
fun JSONObject.getBytesFromHexString(key: String): ByteArray = getBytesFromHexStringOrNull(key) ?: missingField(key)

private fun missingField(key: String): Nothing = error("Required JSON field '$key' is missing or null")
