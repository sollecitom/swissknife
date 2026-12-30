package sollecitom.libs.swissknife.json.utils

import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Clock
import java.math.BigDecimal
import java.math.BigInteger

@TestInstance(PER_CLASS)
class JsonExtensionsTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class LongExtensions {

        @Test
        fun `getting a long value that exists`() {

            val json = JSONObject().put("count", 42L)

            val result = json.getLongOrNull("count")

            assertThat(result).isEqualTo(42L)
        }

        @Test
        fun `getting a long value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getLongOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a required long value`() {

            val json = JSONObject().put("count", 99L)

            val result = json.getRequiredLong("count")

            assertThat(result).isEqualTo(99L)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class StringExtensions {

        @Test
        fun `getting a string value that exists`() {

            val json = JSONObject().put("name", "test")

            val result = json.getStringOrNull("name")

            assertThat(result).isEqualTo("test")
        }

        @Test
        fun `getting a string value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getStringOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a required string value`() {

            val json = JSONObject().put("name", "value")

            val result = json.getRequiredString("name")

            assertThat(result).isEqualTo("value")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class IntExtensions {

        @Test
        fun `getting an int value that exists`() {

            val json = JSONObject().put("age", 25)

            val result = json.getIntOrNull("age")

            assertThat(result).isEqualTo(25)
        }

        @Test
        fun `getting an int value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getIntOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a required int value`() {

            val json = JSONObject().put("age", 30)

            val result = json.getRequiredInt("age")

            assertThat(result).isEqualTo(30)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class DoubleExtensions {

        @Test
        fun `getting a double value that exists`() {

            val json = JSONObject().put("rate", 3.14)

            val result = json.getDoubleOrNull("rate")

            assertThat(result).isEqualTo(3.14)
        }

        @Test
        fun `getting a double value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getDoubleOrNull("missing")

            assertThat(result).isNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class BooleanExtensions {

        @Test
        fun `getting a boolean value that exists`() {

            val json = JSONObject().put("active", true)

            val result = json.getBooleanOrNull("active")

            assertThat(result).isEqualTo(true)
        }

        @Test
        fun `getting a boolean value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getBooleanOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a required boolean value`() {

            val json = JSONObject().put("active", false)

            val result = json.getRequiredBoolean("active")

            assertThat(result).isEqualTo(false)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class BigIntegerExtensions {

        @Test
        fun `getting a big integer value that exists`() {

            val expected = BigInteger("12345678901234567890")
            val json = JSONObject().put("big", expected)

            val result = json.getBigIntegerOrNull("big")

            assertThat(result).isEqualTo(expected)
        }

        @Test
        fun `getting a big integer value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getBigIntegerOrNull("missing")

            assertThat(result).isNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class BigDecimalExtensions {

        @Test
        fun `getting a big decimal value that exists`() {

            val expected = BigDecimal("123.456")
            val json = JSONObject().put("decimal", expected)

            val result = json.getBigDecimalOrNull("decimal")

            assertThat(result).isEqualTo(expected)
        }

        @Test
        fun `getting a big decimal value that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getBigDecimalOrNull("missing")

            assertThat(result).isNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class JSONObjectExtensions {

        @Test
        fun `getting a nested JSON object that exists`() {

            val nested = JSONObject().put("key", "value")
            val json = JSONObject().put("nested", nested)

            val result = json.getJSONObjectOrNull("nested")

            assertThat(result).isNotNull()
            assertThat(result!!.getString("key")).isEqualTo("value")
        }

        @Test
        fun `getting a nested JSON object that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getJSONObjectOrNull("missing")

            assertThat(result).isNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ArrayExtensions {

        @Test
        fun `getting an array that exists`() {

            val array = JSONArray().put("a").put("b")
            val json = JSONObject().put("items", array)

            val result = json.getArrayOrNull("items")

            assertThat(result).isNotNull()
            assertThat(result!!.length()).isEqualTo(2)
        }

        @Test
        fun `getting an array that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getArrayOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a string array`() {

            val json = JSONObject().put("tags", JSONArray().put("a").put("b").put("c"))

            val result = json.getRequiredStringArray("tags")

            assertThat(result).isEqualTo(listOf("a", "b", "c"))
        }

        @Test
        fun `getting an int array`() {

            val json = JSONObject().put("numbers", JSONArray().put(1).put(2).put(3))

            val result = json.getRequiredIntArray("numbers")

            assertThat(result).isEqualTo(listOf(1, 2, 3))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class DeepEquality {

        @Test
        fun `deep equals returns true for equal JSON objects`() {

            val json1 = JSONObject().put("a", 1).put("b", "test")
            val json2 = JSONObject().put("a", 1).put("b", "test")

            val result = json1.deepEquals(json2)

            assertThat(result).isTrue()
        }

        @Test
        fun `deep equals returns false for different JSON objects`() {

            val json1 = JSONObject().put("a", 1)
            val json2 = JSONObject().put("a", 2)

            val result = json1.deepEquals(json2)

            assertThat(result).isFalse()
        }

        @Test
        fun `deep equals for JSON arrays`() {

            val array1 = JSONArray().put(1).put(2)
            val array2 = JSONArray().put(1).put(2)

            val result = array1.deepEquals(array2)

            assertThat(result).isTrue()
        }

        @Test
        fun `deep hash code is consistent for equal objects`() {

            val json1 = JSONObject().put("a", 1)
            val json2 = JSONObject().put("a", 1)

            assertThat(json1.deepHashCode()).isEqualTo(json2.deepHashCode())
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class InstantExtensions {

        @Test
        fun `putting and getting an instant`() {

            val instant = Clock.System.now()
            val json = JSONObject().putInstant("time", instant)

            val result = json.getInstantOrNull("time")

            assertThat(result).isEqualTo(instant)
        }

        @Test
        fun `getting an instant that does not exist returns null`() {

            val json = JSONObject()

            val result = json.getInstantOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `getting a required instant`() {

            val instant = Clock.System.now()
            val json = JSONObject().putInstant("time", instant)

            val result = json.getRequiredInstant("time")

            assertThat(result).isEqualTo(instant)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ByteEncodingExtensions {

        @Test
        fun `putting and getting bytes as base64`() {

            val bytes = "hello".toByteArray()
            val json = JSONObject().putBytesAsBase64String("data", bytes)

            val result = json.getBytesFromBase64String("data")

            assertThat(result.toList()).isEqualTo(bytes.toList())
        }

        @Test
        fun `getting base64 bytes that do not exist returns null`() {

            val json = JSONObject()

            val result = json.getBytesFromBase64StringOrNull("missing")

            assertThat(result).isNull()
        }

        @Test
        fun `putting and getting bytes as hex string`() {

            val bytes = byteArrayOf(0x0A, 0x1B, 0x2C)
            val json = JSONObject().putBytesAsHexString("data", bytes)

            val result = json.getBytesFromHexString("data")

            assertThat(result.toList()).isEqualTo(bytes.toList())
        }

        @Test
        fun `getting hex bytes that do not exist returns null`() {

            val json = JSONObject()

            val result = json.getBytesFromHexStringOrNull("missing")

            assertThat(result).isNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class StrictNumbers {

        @Test
        fun `an int with a fraction is rejected, naming the field`() {

            val json = JSONObject().put("count", 1.5)

            val result = catchingFailures { json.getIntOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `an int that overflows is rejected, naming the field`() {

            val json = JSONObject().put("count", Int.MAX_VALUE.toLong() + 1)

            val result = catchingFailures { json.getIntOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `an int that isn't a number is rejected, naming the field`() {

            val json = JSONObject().put("count", "many")

            val result = catchingFailures { json.getIntOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `a required int with a fraction is rejected, naming the field`() {

            val json = JSONObject().put("count", 1.5)

            val result = catchingFailures { json.getRequiredInt("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `an int whose fraction is zero`() {

            val json = JSONObject("{\"count\": 2.0}")

            val result = json.getIntOrNull("count")

            assertThat(result).isEqualTo(2)
        }

        @Test
        fun `an int that is null`() {

            val json = JSONObject().put("count", JSONObject.NULL)

            val result = json.getIntOrNull("count")

            assertThat(result).isNull()
        }

        @Test
        fun `an int array with a fraction is rejected`() {

            val json = JSONObject().put("numbers", JSONArray().put(1).put(2.5))

            val result = catchingFailures { json.getIntArrayOrNull("numbers") }

            assertThat(result).failedThrowing<ArithmeticException>()
        }

        @Test
        fun `a long that overflows is rejected, naming the field`() {

            val json = JSONObject("""{"count": 92233720368547758070}""")

            val result = catchingFailures { json.getLongOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }

        @Test
        fun `a long with a huge exponent is rejected, naming the field`() {

            val json = JSONObject("""{"count": 1e1000000000}""")

            val result = catchingFailures { json.getLongOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }

        @Test
        fun `a long with a tiny exponent is rejected, naming the field`() {

            val json = JSONObject("""{"count": 1e-1000000000}""")

            val result = catchingFailures { json.getLongOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }

        @Test
        fun `a required long with a fraction is rejected, naming the field`() {

            val json = JSONObject().put("count", 1.5)

            val result = catchingFailures { json.getRequiredLong("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ValuesOfTheWrongType {

        private val json = JSONObject().put("text", "not what was asked for").put("number", 42).put("object", JSONObject()).put("array", JSONArray())

        @Test
        fun `a value of the wrong type reads as absent`() {

            assertThat(json.getBigIntegerOrNull("text")).isNull()
            assertThat(json.getBigDecimalOrNull("text")).isNull()
            assertThat(json.getStringOrNull("number")).isNull()
            assertThat(json.getJSONObjectOrNull("text")).isNull()
            assertThat(json.getDoubleOrNull("object")).isNull()
            assertThat(json.getArrayOrNull("object")).isNull()
            assertThat(json.getBooleanOrNull("text")).isNull()
        }

        @Test
        fun `a big integer far too small to be a whole number truncates to zero`() {

            val tiny = JSONObject("""{"x": 1e-999999999}""")

            assertThat(tiny.getBigIntegerOrNull("x")).isEqualTo(BigInteger.ZERO)
        }

        @Test
        @Timeout(5)
        fun `a big integer whose truncation would take a huge power of ten truncates to zero at once`() {

            val tiny = JSONObject("""{"x": 1e-600000000, "y": "1e-600000000", "z": -0.5}""")

            assertThat(tiny.getBigIntegerOrNull("x")).isEqualTo(BigInteger.ZERO)
            assertThat(tiny.getBigIntegerOrNull("y")).isEqualTo(BigInteger.ZERO)
            assertThat(tiny.getBigIntegerOrNull("z")).isEqualTo(BigInteger.ZERO)
        }

        @Test
        fun `an item that isn't an object reads as absent`() {

            val array = JSONArray().put("text").put(JSONObject.NULL).put(JSONObject().put("key", "value"))

            assertThat(array.getItem(0)).isNull()
            assertThat(array.getItem(1)).isNull()
            assertThat(array.getItem(3)).isNull()
            assertThat(array.getItem(2)).isNotNull()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class NumbersWrittenAsText {

        private val millionDigits = "9".repeat(1_000_000)

        @Test
        fun `an int written as text is refused, since only a JSON number is a number`() {

            val json = JSONObject().put("count", "42")

            val result = catchingFailures { json.getIntOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `a long written as text is refused, since only a JSON number is a number`() {

            val json = JSONObject().put("count", "42")

            val result = catchingFailures { json.getLongOrNull("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }

        @Test
        @Timeout(5)
        fun `a long written as text of a million digits is refused at once`() {

            val json = JSONObject().put("count", millionDigits)

            val result = catchingFailures { json.getRequiredLong("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_A_LONG)
        }

        @Test
        @Timeout(5)
        fun `an int written as text of a million digits is refused at once`() {

            val json = JSONObject().put("count", millionDigits)

            val result = catchingFailures { json.getRequiredInt("count") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage(NOT_AN_INT)
        }

        @Test
        fun `an int array item written as text is refused, naming the item and the field`() {

            val json = JSONObject().put("numbers", JSONArray().put(1).put("2"))

            val result = catchingFailures { json.getIntArrayOrNull("numbers") }

            assertThat(result).failedThrowing<IllegalArgumentException>().hasMessage("Item 1 of JSON field 'numbers' is not a number")
        }

        @Test
        @Timeout(5)
        fun `an int array item written as text of a million digits is refused at once`() {

            val json = JSONObject().put("numbers", JSONArray().put(millionDigits))

            val result = catchingFailures { json.getRequiredIntArray("numbers") }

            assertThat(result).failedThrowing<IllegalArgumentException>()
        }

        @Test
        @Timeout(5)
        fun `an int array item of a huge magnitude is refused at once`() {

            val json = JSONObject("""{"numbers": [1e1000000000]}""")

            val result = catchingFailures { json.getRequiredIntArray("numbers") }

            assertThat(result).failedThrowing<ArithmeticException>()
        }

        @Test
        @Timeout(5)
        fun `a big integer or big decimal written as text of a million digits reads as absent at once`() {

            val json = JSONObject().put("big", millionDigits).put("tiny", "1e-$millionDigits")

            assertThat(json.getBigIntegerOrNull("big")).isNull()
            assertThat(json.getBigDecimalOrNull("big")).isNull()
            assertThat(json.getBigIntegerOrNull("tiny")).isNull()
        }

        @Test
        fun `a big integer or big decimal written as text of a usual length still reads`() {

            val json = JSONObject().put("big", "12345678901234567890").put("decimal", "123.456")

            assertThat(json.getBigIntegerOrNull("big")).isEqualTo(BigInteger("12345678901234567890"))
            assertThat(json.getBigDecimalOrNull("decimal")).isEqualTo(BigDecimal("123.456"))
        }
    }

    private companion object {
        const val NOT_AN_INT = "JSON field 'count' is not a whole number within the range of Int"
        const val NOT_A_LONG = "JSON field 'count' is not a whole number within the range of Long"
    }
}
