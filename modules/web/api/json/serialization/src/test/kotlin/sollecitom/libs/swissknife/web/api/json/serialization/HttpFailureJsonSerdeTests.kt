package sollecitom.libs.swissknife.web.api.json.serialization

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import org.json.JSONObject
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName
import sollecitom.libs.swissknife.web.api.domain.failure.http.HttpReason
import sollecitom.libs.swissknife.web.api.domain.failure.http.InvalidRequest
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.ServerFailed
import sollecitom.libs.swissknife.web.api.domain.failure.http.UnsupportedMediaType
import sollecitom.libs.swissknife.web.api.test.utils.samples
import java.util.concurrent.TimeUnit

@TestInstance(PER_CLASS)
class HttpFailureJsonSerdeTests {

    private val serde = HttpFailure.httpReasonsJsonSerde
    private val tooLarge = RequestBodyTooLarge(maximumSizeInBytes = 1024, measured = RequestBodyTooLarge.Measured.AsSent)

    @ParameterizedTest
    @MethodSource("samples")
    fun `every reason swissknife declares is written and read back as itself`(sample: TestArgument<HttpFailure>) {

        val json = serde.serialize(sample.value)

        assertThat(serde.deserialize(json)).isEqualTo(sample.value)
    }

    @ParameterizedTest
    @MethodSource("samples")
    fun `every reason swissknife declares keeps its promised wire form`(sample: TestArgument<HttpFailure>) {

        val wireForm = wireFormsByReasonName.getValue((sample.value as HttpFailure.Declared).reason.value)

        val wire = serde.serialize(sample.value).toString()

        assertThat(JSONObject(wire).toMap()).isEqualTo(JSONObject(wireForm).toMap())
    }

    @Test
    fun `every reason swissknife declares has its promised wire form pinned`() {

        assertThat(wireFormsByReasonName.keys).isEqualTo(HttpReason.samples.map { it.reason.value }.toSet())
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ReadingWhatItDoesNotKnow {

        @Test
        fun `an unknown reason reads as its code's Unrecognised case, keeping its name, effect, status and fields`() {

            val json = JSONObject("""{ "type": "/problems/refused", "reason": "http.too-many-cookies", "status": 400, "effect": "not-applied", "cookie-count": 300, "names": ["a", "b"] }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = "http.too-many-cookies", effect = Effect.NotApplied, status = 400, fields = mapOf("cookie-count" to "300", "names" to """["a","b"]""")))
        }

        @Test
        fun `an unknown code reads as the root's Unrecognised case, keeping its type and what came with it`() {

            val json = JSONObject("""{ "type": "/problems/conflicting", "reason": "http.version-conflict", "status": 409, "effect": "not-applied", "current-version": 3 }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Unrecognised(type = "/problems/conflicting", effect = Effect.NotApplied, reason = "http.version-conflict", status = 409, fields = mapOf("current-version" to "3")))
        }

        @Test
        fun `an unknown code without an effect may have applied`() {

            val json = JSONObject("""{ "type": "/problems/conflicting", "reason": "http.version-conflict" }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isInstanceOf<HttpFailure.Unrecognised>().transform { it.effect }.isEqualTo(Effect.MayHaveApplied)
        }

        @ParameterizedTest
        @MethodSource("unknownEffects")
        fun `an effect the reader doesn't know may have applied, on an unknown code`(effect: TestArgument<Any>) {

            val json = JSONObject().put("type", "/problems/conflicting").put("reason", "http.version-conflict").put("effect", effect.value)

            val failure = serde.deserialize(json)

            assertThat(failure).isInstanceOf<HttpFailure.Unrecognised>().transform { it.effect }.isEqualTo(Effect.MayHaveApplied)
        }

        @ParameterizedTest
        @MethodSource("unknownEffects")
        fun `an effect the reader doesn't know may have applied, on a known refusal, which then contradicts the refusal and reads as unrecognised`(effect: TestArgument<Any>) {

            val json = serde.serialize(UnsupportedMediaType).put("effect", effect.value)

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = UnsupportedMediaType.reason.value, effect = Effect.MayHaveApplied, status = 415, fields = emptyMap()))
        }

        @ParameterizedTest
        @MethodSource("unknownEffects")
        fun `an effect the reader doesn't know may have applied, on a known reason that may have applied, which then reads as that reason`(effect: TestArgument<Any>) {

            val json = serde.serialize(ServerFailed).put("effect", effect.value)

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(ServerFailed)
        }

        @Test
        fun `a known reason without an effect may have applied, which contradicts a refusal`() {

            val json = serde.serialize(UnsupportedMediaType).apply { remove("effect") }

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = UnsupportedMediaType.reason.value, effect = Effect.MayHaveApplied, status = 415, fields = emptyMap()))
        }

        @Test
        fun `a known reason with a contradicting effect reads as its code's Unrecognised case, with the effect it was sent`() {

            val json = serde.serialize(tooLarge).put("effect", "may-have-applied")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = RequestBodyTooLarge.NAME.value, effect = Effect.MayHaveApplied, status = 413, fields = mapOf("maximum-size-in-bytes" to "1024", "measured" to "\"as-sent\"")))
        }

        @Test
        fun `a body without a type reads as the root's Unrecognised case, with the type about blank`() {

            val json = JSONObject("""{ "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": 1024 }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Unrecognised(type = "about:blank", effect = Effect.NotApplied, reason = "http.request-body-too-large", status = 413, fields = mapOf("maximum-size-in-bytes" to "1024")))
        }

        @Test
        fun `a body with the type about blank reads as the root's Unrecognised case`() {

            val json = JSONObject("""{ "type": "about:blank", "status": 502 }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Unrecognised(type = "about:blank", effect = Effect.MayHaveApplied, reason = null, status = 502, fields = emptyMap()))
        }

        @Test
        fun `a status member disagreeing with the reason's status doesn't decide the case`() {

            val json = serde.serialize(tooLarge).put("status", 502)

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(tooLarge)
        }

        @Test
        @Timeout(value = 5, unit = TimeUnit.SECONDS)
        fun `a status sent as a string is ignored, however many digits it has`() {

            val json = serde.serialize(UnsupportedMediaType).put("status", "4".repeat(1_000_000))

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(UnsupportedMediaType)
        }

        @Test
        fun `a status sent as a string reads as no status on a failure kept as sent`() {

            val json = JSONObject().put("type", "/problems/conflicting").put("status", "409")

            val failure = serde.deserialize(json)

            assertThat(failure).isInstanceOf<HttpFailure.Unrecognised>().transform { it.status }.isNull()
        }

        @Test
        @Timeout(value = 5, unit = TimeUnit.SECONDS)
        fun `a maximum size sent as a string of a million digits doesn't read, quickly`() {

            val json = serde.serialize(tooLarge).put("maximum-size-in-bytes", "9".repeat(1_000_000))

            val failure = serde.deserialize(json)

            assertThat(failure).isInstanceOf<HttpFailure.Refused.Unrecognised>().transform { it.reason }.isEqualTo(RequestBodyTooLarge.NAME.value)
        }

        @Test
        fun `a known reason sent under another code reads as that code's Unrecognised case`() {

            val json = serde.serialize(ServerFailed).put("type", "/problems/refused")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = ServerFailed.reason.value, effect = Effect.MayHaveApplied, status = 500, fields = emptyMap()))
        }

        @ParameterizedTest
        @MethodSource("unreadableFacts")
        fun `a known reason whose facts don't read reads as its code's Unrecognised case`(facts: TestArgument<JSONObject>) {

            val json = facts.value.put("type", "/problems/refused").put("reason", RequestBodyTooLarge.NAME.value).put("status", 413).put("effect", "not-applied")

            val failure = serde.deserialize(json)

            assertThat(failure).isInstanceOf<HttpFailure.Refused.Unrecognised>().transform { it.reason }.isEqualTo(RequestBodyTooLarge.NAME.value)
        }

        @Test
        fun `an invalid request with a problem the reader doesn't know keeps its reason, and the problem by name`() {

            val json = JSONObject("""{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ { "location": "body", "name": "a", "expected": "object", "problem": "too-deep" } ] }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(InvalidRequest(failures = listOf(InvalidRequest.Failure(location = "body", name = "a", expected = "object", problem = InvalidRequest.Failure.Problem.Unrecognised("too-deep")))))
        }

        @Test
        fun `a request body over the limit with a measure the reader doesn't know keeps its reason, and the measure by name`() {

            val json = JSONObject("""{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": 1024, "measured": "after-decryption" }""")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(RequestBodyTooLarge(maximumSizeInBytes = 1024, measured = RequestBodyTooLarge.Measured.Unrecognised("after-decryption")))
        }

        @Test
        fun `facts the reader doesn't know beside a known reason's are ignored`() {

            val json = serde.serialize(tooLarge).put("limit-applies-to", "decompressed")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(tooLarge)
        }

        @ParameterizedTest
        @MethodSource("hostileBodies")
        fun `any JSON object reads as a failure`(body: TestArgument<String>) {

            val failure = serde.deserialize(JSONObject(body.value))

            assertThat(failure).isInstanceOf<HttpFailure.Undeclared>()
        }

        private fun unknownEffects() = parameterizedTestArguments<Any>(
            "a newer effect" to "partly-applied",
            "a non-word" to "%%!",
            "a number" to 3,
            "an object" to JSONObject().put("applied", true),
        )

        private fun unreadableFacts() = parameterizedTestArguments(
            "missing" to JSONObject(),
            "text" to JSONObject().put("maximum-size-in-bytes", "large").put("measured", "as-sent"),
            "a number as text" to JSONObject().put("maximum-size-in-bytes", "1024").put("measured", "as-sent"),
            "fractional" to JSONObject().put("maximum-size-in-bytes", 1.5).put("measured", "as-sent"),
            "zero" to JSONObject().put("maximum-size-in-bytes", 0).put("measured", "as-sent"),
            "beyond a long" to JSONObject("""{ "maximum-size-in-bytes": 1e400, "measured": "as-sent" }"""),
            "without a measure" to JSONObject().put("maximum-size-in-bytes", 1024),
            "a measure that isn't text" to JSONObject().put("maximum-size-in-bytes", 1024).put("measured", 7),
        )

        private fun hostileBodies() = parameterizedTestArguments(
            "empty" to "{}",
            "every common member of the wrong type" to """{ "type": 1, "reason": [], "status": "x", "effect": {} }""",
            "a huge status" to """{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 1e999999999, "effect": "not-applied" }""",
            "nested facts under a known code" to """{ "type": "/problems/failed", "reason": "x", "deep": { "a": [ { "b": [ 1, 2, { "c": null } ] } ] } }""",
            "a known reason with failures that aren't objects" to """{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ 1, "two" ] }""",
            "null members" to """{ "type": null, "reason": null, "status": null, "effect": null }""",
        )
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class WritingWhatItDoesNotKnow {

        @ParameterizedTest
        @MethodSource("undeclaredFailures")
        fun `a failure kept as sent is written and read back as itself`(failure: TestArgument<HttpFailure>) {

            val json = serde.serialize(failure.value)

            assertThat(serde.deserialize(json)).isEqualTo(failure.value)
        }

        @Test
        fun `a measure the reader didn't know can't be written, since the published schema refuses it`() {

            val received = RequestBodyTooLarge(maximumSizeInBytes = 1024, measured = RequestBodyTooLarge.Measured.Unrecognised("after-decryption"))

            val attempt = catchingFailures { serde.serialize(received) }

            assertThat(attempt).failedThrowing<IllegalArgumentException>()
        }

        @Test
        fun `a problem the reader didn't know can't be written, since the published schema refuses it`() {

            val received = InvalidRequest(failures = listOf(InvalidRequest.Failure(location = "body", name = "a", expected = "object", problem = InvalidRequest.Failure.Problem.Unrecognised("too-deep"))))

            val attempt = catchingFailures { serde.serialize(received) }

            assertThat(attempt).failedThrowing<IllegalArgumentException>()
        }

        private fun undeclaredFailures() = parameterizedTestArguments<HttpFailure>(
            "a refusal" to HttpFailure.Refused.Unrecognised(reason = "http.too-many-cookies", effect = Effect.NotApplied, status = 400, fields = mapOf("names" to """["a","b"]""", "nested" to """{"a":1}""")),
            "a missing thing" to HttpFailure.Missing.Unrecognised(reason = "app.unknown-tenant", effect = Effect.NotApplied, status = 404, fields = mapOf("tenant" to "\"t-1\"")),
            "an unavailable service" to HttpFailure.Unavailable.Unrecognised(reason = null, effect = Effect.NotApplied, status = null, fields = emptyMap()),
            "a failure" to HttpFailure.Failed.Unrecognised(reason = "http.disk-full", effect = Effect.Applied, status = 500, fields = emptyMap()),
            "an unknown code" to HttpFailure.Unrecognised(type = "/problems/conflicting", effect = Effect.MayHaveApplied, reason = "app.conflict", status = 409, fields = mapOf("version" to "3")),
            "no code" to HttpFailure.Unrecognised(type = "about:blank", effect = Effect.MayHaveApplied, reason = null, status = null, fields = emptyMap()),
        )
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Codecs {

        @Test
        fun `a serde refuses two codecs for the same reason name`() {

            val attempt = catchingFailures { HttpFailureJsonSerde(HttpReason.jsonCodecs + HttpReasonJsonCodec.withoutFacts(AnotherUnsupportedMediaType)) }

            assertThat(attempt).failedThrowing<IllegalArgumentException>()
        }

        @Test
        fun `a reason without a codec can't be written`() {

            val attempt = catchingFailures { HttpFailureJsonSerde(emptySet()).serialize(UnsupportedMediaType) }

            assertThat(attempt).failedThrowing<IllegalStateException>()
        }

        @Test
        fun `a codec can't write a common member as a fact`() {

            val serde = HttpFailureJsonSerde(setOf(StatusOverwritingCodec))

            val attempt = catchingFailures { serde.serialize(OverwrittenReason) }

            assertThat(attempt).failedThrowing<IllegalStateException>()
        }
    }

    private fun samples() = parameterizedTestArguments(*HttpReason.samples.map { it.reason.value to it as HttpFailure }.toTypedArray())

    // Keyed by name, so a reason without a pinned form is named by the test comparing these names with the samples'.
    private val wireFormsByReasonName: Map<String, String> = mapOf(
        "http.request-body-too-large" to """{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": 1048576, "measured": "decompressed" }""",
        "http.request-body-unreadable" to """{ "type": "/problems/refused", "reason": "http.request-body-unreadable", "status": 400, "effect": "not-applied" }""",
        "http.request-body-timed-out" to """{ "type": "/problems/refused", "reason": "http.request-body-timed-out", "status": 408, "effect": "not-applied" }""",
        "http.request-body-not-gzip" to """{ "type": "/problems/refused", "reason": "http.request-body-not-gzip", "status": 400, "effect": "not-applied" }""",
        "http.invalid-request" to """{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ { "location": "body", "name": "pagination", "expected": "object", "problem": "invalid" }, { "location": "query", "name": "count", "expected": "integer", "problem": "missing" } ] }""",
        "http.unsupported-media-type" to """{ "type": "/problems/refused", "reason": "http.unsupported-media-type", "status": 415, "effect": "not-applied" }""",
        "http.server-failed" to """{ "type": "/problems/failed", "reason": "http.server-failed", "status": 500, "effect": "may-have-applied" }""",
    )

    private data object AnotherUnsupportedMediaType : HttpFailure.Refused, HttpFailure.Declared {

        override val reason = UnsupportedMediaType.reason
        override val status = UnsupportedMediaType.status
    }

    private data object OverwrittenReason : HttpFailure.Refused, HttpFailure.Declared {

        override val reason = ReasonName("test.overwritten")
        override val status = UnsupportedMediaType.status
    }

    private object StatusOverwritingCodec : HttpReasonJsonCodec<OverwrittenReason> {

        override val type = OverwrittenReason::class.java
        override val name = OverwrittenReason.reason

        override fun writeFacts(reason: OverwrittenReason, facts: JSONObject) {
            facts.put("status", 200)
        }

        override fun readFacts(facts: JSONObject) = OverwrittenReason
    }
}
