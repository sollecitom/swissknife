package sollecitom.libs.swissknife.json.utils

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class JsonParsingTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class Objects {

        @ParameterizedTest
        @MethodSource("nonStandardTexts")
        fun `attempting to parse text that isn't standard JSON`(text: TestArgument<String>) {

            val attempt = runCatching { JSONObject.parse(text.value) }

            assertThat(attempt).failedThrowing<JSONException>()
        }

        private fun nonStandardTexts() = parameterizedTestArguments(
            "content after the object" to """{"a":1} trailing""",
            "a second object" to """{"a":1}{"b":2}""",
            "an unquoted name" to """{a:1}""",
            "single quotes" to """{'a':'b'}""",
            "an unquoted value" to """{"a":hello}""",
            "a trailing comma" to """{"a":1,}""",
            "a hexadecimal number" to """{"n":0x1F}""",
            "a leading zero" to """{"n":01}""",
            "a Java float suffix" to """{"n":1.0f}""",
            "a Java double suffix" to """{"n":1e5d}""",
            "a hexadecimal float" to """{"n":0x1.8p1}""",
            "a comment" to """{"a":1} // note""",
            "a duplicate name" to """{"a":1,"a":2}""",
            "a NUL followed by content" to "{\"a\":1}\u0000 trailing",
            "a raw control character in a string" to "{\"a\":\"x\u0001y\"}",
            "a raw control character between tokens" to "{\"a\":\u00011}",
            "an escaped single quote" to """{"a":"it\'s"}""",
            "an escaped lone high surrogate" to """{"a":"\uD800"}""",
            "an escaped lone low surrogate" to """{"a":"\uDC00"}""",
            "an escaped lone surrogate in a name" to """{"\uD800":1}""",
            "a raw lone surrogate" to "{\"a\":\"\uD800\"}",
            "nesting deeper than the maximum" to nestedObject(depth = JsonParsing.MAX_NESTING_DEPTH + 1),
            "a number longer than the maximum" to """{"n":${"1".repeat(JsonParsing.MAX_NUMBER_LENGTH + 1)}}""",
            "an array" to "[1]",
            "nothing" to "",
            "only whitespace" to "  ",
        )

        @ParameterizedTest
        @MethodSource("standardTexts")
        fun `parsing standard JSON`(text: TestArgument<String>) {

            val attempt = runCatching { JSONObject.parse(text.value) }

            assertThat(attempt).isSuccess()
        }

        private fun standardTexts() = parameterizedTestArguments(
            "surrounded by whitespace" to " \n {\"a\":1} \t\r\n",
            "nested to the maximum" to nestedObject(depth = JsonParsing.MAX_NESTING_DEPTH),
            "a number beyond the range of a double" to """{"n":1e400}""",
            "a surrogate pair written raw" to "{\"a\":\"\uD83D\uDE00\"}",
            "a number of the maximum length" to """{"n":${"1".repeat(JsonParsing.MAX_NUMBER_LENGTH)}}""",
        )

        @Test
        fun `parsing every escape the standard defines`() {

            val text = """{"a":"\"\\\/\b\f\n\r\t\u00e9\uD83D\uDE00"}"""

            val parsed = JSONObject.parse(text)

            assertThat(parsed.getString("a")).isEqualTo("\"\\/\b\u000C\n\r\té\uD83D\uDE00")
        }

        @Test
        fun `parsing UTF-8 bytes`() {

            val bytes = "{\"a\":\"é\"}".encodeToByteArray()

            val parsed = JSONObject.parse(bytes)

            assertThat(parsed.getString("a")).isEqualTo("é")
        }

        @ParameterizedTest
        @MethodSource("nonUtf8Bytes")
        fun `attempting to parse bytes that aren't UTF-8`(bytes: TestArgument<ByteArray>) {

            val attempt = runCatching { JSONObject.parse(bytes.value) }

            assertThat(attempt).failedThrowing<JSONException>()
        }

        private fun nonUtf8Bytes() = parameterizedTestArguments(
            "a truncated sequence" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0xC3.toByte()) + "\"}".encodeToByteArray(),
            "an encoded surrogate" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()) + "\"}".encodeToByteArray(),
            "a stray continuation byte" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0x80.toByte()) + "\"}".encodeToByteArray(),
        )

        @Test
        fun `attempting to parse a malformed text whose refusal could repeat it`() {

            val secret = "s3cr3t-value"

            val attempt = runCatching { JSONObject.parse("{\"a\":$secret}") }

            assertThat(attempt).failedThrowing<JSONException>().prop(Throwable::message).isNotNull().doesNotContain(secret)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Arrays {

        @Test
        fun `parsing a standard JSON array`() {

            val parsed = JSONArray.parse("[1,2]")

            assertThat(parsed.toList()).containsExactly(1, 2)
        }

        @Test
        fun `attempting to parse an array followed by content`() {

            val attempt = runCatching { JSONArray.parse("[1,2] x") }

            assertThat(attempt).failedThrowing<JSONException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class LeadingValues {

        @Test
        fun `parsing the object a text starts with`() {

            val text = """{"a":1}
                |a log line that follows""".trimMargin()

            val parsed = JSONObject.parseLeadingValue(text)

            assertThat(parsed.getRequiredInt("a")).isEqualTo(1)
        }

        @Test
        fun `attempting to parse a leading object that isn't standard JSON`() {

            val attempt = runCatching { JSONObject.parseLeadingValue("""{"a":1,} a log line""") }

            assertThat(attempt).failedThrowing<JSONException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Attempts {

        @Test
        fun `attempting to parse text that is a JSON object`() {

            val outcome = JSONObject.attemptToParse("""{"a":"b"}""")

            assertThat(outcome).isInstanceOf<JsonParsing.Parsed<JSONObject>>().prop(JsonParsing.Parsed<JSONObject>::value).transform { it.getString("a") }.isEqualTo("b")
        }

        @Test
        fun `attempting to parse text that isn't JSON`() {

            val outcome = JSONObject.attemptToParse("plain text")

            assertThat(outcome).isInstanceOf<JsonParsing.Malformed>()
        }

        @Test
        fun `attempting to parse a JSON object as an array`() {

            val outcome = JSONArray.attemptToParse("""{"a":"b"}""")

            assertThat(outcome).isInstanceOf<JsonParsing.Malformed>()
        }
    }

    private fun nestedObject(depth: Int): String = "{\"a\":${"[".repeat(depth - 1)}${"]".repeat(depth - 1)}}"
}
