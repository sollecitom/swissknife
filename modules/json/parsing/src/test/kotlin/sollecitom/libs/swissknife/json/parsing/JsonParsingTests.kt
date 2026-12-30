package sollecitom.libs.swissknife.json.parsing

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.each
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSameInstanceAs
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
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack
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

            val attempt = catchingFailures { JSONObject.parse(text.value) }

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
            "an exponent beyond the maximum" to """{"n":1e${JsonParsing.MAX_EXPONENT_MAGNITUDE + 1}}""",
            "a negative exponent beyond the maximum" to """{"n":1e-${JsonParsing.MAX_EXPONENT_MAGNITUDE + 1}}""",
            "an exponent of nine digits" to """{"n":1e999999999}""",
            "an array" to "[1]",
            "nothing" to "",
            "only whitespace" to "  ",
        )

        @ParameterizedTest
        @MethodSource("standardTexts")
        fun `parsing standard JSON`(text: TestArgument<String>) {

            val attempt = catchingFailures { JSONObject.parse(text.value) }

            assertThat(attempt).isSuccess()
        }

        private fun standardTexts() = parameterizedTestArguments(
            "surrounded by whitespace" to " \n {\"a\":1} \t\r\n",
            "nested to the maximum" to nestedObject(depth = JsonParsing.MAX_NESTING_DEPTH),
            "a number beyond the range of a double" to """{"n":1e400}""",
            "a surrogate pair written raw" to "{\"a\":\"\uD83D\uDE00\"}",
            "an exponent of the maximum" to """{"n":1E+${JsonParsing.MAX_EXPONENT_MAGNITUDE}}""",
            "a number of the maximum length" to """{"n":${"1".repeat(JsonParsing.MAX_NUMBER_LENGTH)}}""",
        )

        @Test
        fun `parsing every escape the standard defines`() {

            val text = """{"a":"\"\\\/\b\f\n\r\t\u00e9\uD83D\uDE00"}"""

            val parsed = JSONObject.parse(text)

            assertThat(parsed.getString("a")).isEqualTo("\"\\/\b\u000C\n\r\té\uD83D\uDE00")
        }

        @Test
        fun `parsing the extreme finite doubles and longs`() {

            val text = """{"largest":1.7976931348623157e308,"smallest":4.9e-324,"maximum":9223372036854775807,"minimum":-9223372036854775808}"""

            val parsed = JSONObject.parse(text)

            assertThat(parsed.getDouble("largest")).isEqualTo(Double.MAX_VALUE)
            assertThat(parsed.getDouble("smallest")).isEqualTo(Double.MIN_VALUE)
            assertThat(parsed.getBigDecimal("maximum").longValueExact()).isEqualTo(Long.MAX_VALUE)
            assertThat(parsed.getBigDecimal("minimum").longValueExact()).isEqualTo(Long.MIN_VALUE)
        }

        @ParameterizedTest
        @MethodSource("textsHidingASecret")
        fun `attempting to parse a malformed text whose refusal could repeat part of it`(text: TestArgument<String>) {

            val attempt = catchingFailures { JSONObject.parse(text.value) }

            assertThat(attempt).failedThrowing<JSONException>().transform("messages along its causes") { refusal -> generateSequence<Throwable>(refusal) { it.cause }.map { it.message.orEmpty() }.toList() }.each { it.doesNotContain(SECRET) }
        }

        @Test
        fun `attempting to parse an object that repeats a name`() {

            val attempt = catchingFailures { JSONObject.parse("""{"a":1,"a":2}""") }

            assertThat(attempt).failedThrowing<JSONException>().prop(Throwable::message).isEqualTo("not standard JSON: an object repeats a name at line 1, column 11")
        }

        private fun textsHidingASecret() = parameterizedTestArguments(
            "an unquoted value" to """{"a":$SECRET}""",
            "a duplicate name" to """{"$SECRET":1,"$SECRET":2}""",
            "an unquoted name" to """{$SECRET:1}""",
            "single quotes" to """{'$SECRET':1}""",
        )

        @Test
        fun `parsing UTF-8 bytes`() {

            val bytes = "{\"a\":\"é\"}".encodeToByteArray()

            val parsed = JSONObject.parse(bytes)

            assertThat(parsed.getString("a")).isEqualTo("é")
        }

        @ParameterizedTest
        @MethodSource("nonUtf8Bytes")
        fun `attempting to parse bytes that aren't UTF-8`(bytes: TestArgument<ByteArray>) {

            val attempt = catchingFailures { JSONObject.parse(bytes.value) }

            assertThat(attempt).failedThrowing<JSONException>()
        }

        private fun nonUtf8Bytes() = parameterizedTestArguments(
            "a truncated sequence" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0xC3.toByte()) + "\"}".encodeToByteArray(),
            "an encoded surrogate" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()) + "\"}".encodeToByteArray(),
            "a stray continuation byte" to "{\"a\":\"".encodeToByteArray() + byteArrayOf(0x80.toByte()) + "\"}".encodeToByteArray(),
        )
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

            val attempt = catchingFailures { JSONArray.parse("[1,2] x") }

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

            assertThat(parsed.get("a")).isEqualTo(1)
        }

        @Test
        fun `attempting to parse a leading object that isn't standard JSON`() {

            val attempt = catchingFailures { JSONObject.parseLeadingValue("""{"a":1,} a log line""") }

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

            assertThat(outcome).isInstanceOf<JsonParsing.Malformed>().prop(JsonParsing.Malformed::kind).isEqualTo(JsonParsing.Malformed.Kind.NotAnArray)
        }

        @Test
        fun `attempting to parse bytes that are a JSON object`() {

            val outcome = JSONObject.attemptToParse("""{"a":"b"}""".encodeToByteArray())

            assertThat(outcome).isInstanceOf<JsonParsing.Parsed<JSONObject>>().prop(JsonParsing.Parsed<JSONObject>::value).transform { it.getString("a") }.isEqualTo("b")
        }

        @Test
        fun `each way of falling short has its kind`() {

            val bytesAndKinds = listOf(
                byteArrayOf(0x7b, 0xc3.toByte(), 0x28, 0x7d) to JsonParsing.Malformed.Kind.NotUtf8,
                "plain text".encodeToByteArray() to JsonParsing.Malformed.Kind.NotJson,
                """{"a":"b"} trailing""".encodeToByteArray() to JsonParsing.Malformed.Kind.NotJson,
                """{"a":"b",}""".encodeToByteArray() to JsonParsing.Malformed.Kind.NotJson,
                """{"a":"b"""".encodeToByteArray() to JsonParsing.Malformed.Kind.NotJson,
                "".encodeToByteArray() to JsonParsing.Malformed.Kind.NotJson,
                nestedObject(JsonParsing.MAX_NESTING_DEPTH + 1).encodeToByteArray() to JsonParsing.Malformed.Kind.LimitExceeded,
                """{"a":${"1".repeat(JsonParsing.MAX_NUMBER_LENGTH + 1)}}""".encodeToByteArray() to JsonParsing.Malformed.Kind.LimitExceeded,
                """{"a":1e${JsonParsing.MAX_EXPONENT_MAGNITUDE + 1}}""".encodeToByteArray() to JsonParsing.Malformed.Kind.LimitExceeded,
                """{"a":1,"a":2}""".encodeToByteArray() to JsonParsing.Malformed.Kind.RefusedByPolicy,
                """{"a":"\ud800"}""".encodeToByteArray() to JsonParsing.Malformed.Kind.RefusedByPolicy,
                """["a"]""".encodeToByteArray() to JsonParsing.Malformed.Kind.NotAnObject,
                "42".encodeToByteArray() to JsonParsing.Malformed.Kind.NotAnObject,
            )

            bytesAndKinds.forEach { (bytes, kind) -> assertThat(JSONObject.attemptToParse(bytes)).isInstanceOf<JsonParsing.Malformed>().prop(JsonParsing.Malformed::kind).isEqualTo(kind) }
        }

        @Test
        fun `one leading byte order mark is dropped from text too, and a second one isn't JSON`() {

            assertThat(JSONObject.parse(BYTE_ORDER_MARK + """{"a":"b"}""").getString("a")).isEqualTo("b")
            assertThat(JSONArray.parse(BYTE_ORDER_MARK + """["a"]""").getString(0)).isEqualTo("a")
            assertThat(JSONObject.attemptToParse(BYTE_ORDER_MARK + """{"a":"b"}""")).isInstanceOf<JsonParsing.Parsed<JSONObject>>()
            assertThat(JSONObject.attemptToParse(BYTE_ORDER_MARK + BYTE_ORDER_MARK + """{"a":"b"}""")).isInstanceOf<JsonParsing.Malformed>().prop(JsonParsing.Malformed::kind).isEqualTo(JsonParsing.Malformed.Kind.NotJson)
            assertThat(catchingFailures { JSONObject.parse(BYTE_ORDER_MARK + BYTE_ORDER_MARK + """{"a":"b"}""") }).failedThrowing<JSONException>()
        }

        @Test
        fun `one leading byte order mark is dropped, and a second one isn't JSON`() {

            val bom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())

            assertThat(JSONObject.attemptToParse(bom + """{"a":"b"}""".encodeToByteArray())).isInstanceOf<JsonParsing.Parsed<JSONObject>>()
            assertThat(JSONObject.attemptToParse(bom + bom + """{"a":"b"}""".encodeToByteArray())).isInstanceOf<JsonParsing.Malformed>().prop(JsonParsing.Malformed::kind).isEqualTo(JsonParsing.Malformed.Kind.NotJson)
        }

        @Test
        fun `org_json's stack overflow, wrapped in its JSONException, is thrown again as itself`() {

            val overflow = StackOverflowError()

            assertFailure { JSONException("JSONArray depth too large to process.", overflow).rethrowStackOverflow() }.isSameInstanceAs(overflow)
        }

        @Test
        fun `a stack overflow a few causes deep is found too`() {

            val overflow = StackOverflowError()

            assertFailure { JSONException("refused", IllegalStateException("inner", overflow)).rethrowStackOverflow() }.isSameInstanceAs(overflow)
        }

        @Test
        fun `a refusal without a stack overflow among its causes returns normally`() {

            val outcome = catchingFailures { JSONException("refused", IllegalStateException("inner")).rethrowStackOverflow() }

            assertThat(outcome).isSuccess()
        }

        // org.json's recursion needs less stack once it has warmed up, so whether depth 512 overflows on a small stack depends on what ran before in this JVM; either outcome is fine, a refusal never is.
        @Test
        fun `parsing at the nesting limit on a small stack either succeeds or overflows, and is never read as the wrong kind of value`() {

            var failure: Throwable? = null
            var outcome: JsonParsing<JSONObject>? = null
            val thread = Thread(null, { outcome = JSONObject.attemptToParse(nestedObject(JsonParsing.MAX_NESTING_DEPTH)) }, "small-stack-parse", SMALL_STACK_BYTES)
            thread.setUncaughtExceptionHandler { _, uncaught -> failure = uncaught }

            thread.start()
            thread.join()

            if (failure != null) assertThat(failure).isNotNull().isInstanceOf<StackOverflowError>() else assertThat(outcome).isNotNull().isInstanceOf<JsonParsing.Parsed<JSONObject>>()
        }

        @Test
        fun `a string over the limit is a limit exceeded`() {

            val outcome = JSONObject.attemptToParse("""{"a":"${"x".repeat(JsonParsing.MAX_STRING_LENGTH + 1)}"}""")

            assertThat(outcome).isInstanceOf<JsonParsing.Malformed>().prop(JsonParsing.Malformed::kind).isEqualTo(JsonParsing.Malformed.Kind.LimitExceeded)
        }
    }

    private companion object {
        const val SECRET = "supersecretpasswordvalue"
        const val BYTE_ORDER_MARK = "\uFEFF"

        // A stack on which org.json's recursion overflows at the nesting limit.
        const val SMALL_STACK_BYTES = 256L * 1024
    }

    @Test
    fun `parsing objects and arrays nested as deeply as parsing allows on the smallest stack a service runs with`() {

        val parsedObject = onASmallStack { catchingFailures { JSONObject.parse(nestedObject(JsonParsing.MAX_NESTING_DEPTH)) } }
        val parsedArray = onASmallStack { catchingFailures { JSONArray.parse("[".repeat(JsonParsing.MAX_NESTING_DEPTH) + "]".repeat(JsonParsing.MAX_NESTING_DEPTH)) } }

        assertThat(parsedObject).isSuccess()
        assertThat(parsedArray).isSuccess()
    }

    private fun nestedObject(depth: Int): String = "{\"a\":${"[".repeat(depth - 1)}${"]".repeat(depth - 1)}}"
}
