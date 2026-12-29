package sollecitom.libs.swissknife.web.api.json.serialization

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import org.json.JSONObject
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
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

@TestInstance(PER_CLASS)
class HttpFailureJsonSerdeTests {

    private val serde = HttpFailure.jsonSerde

    @ParameterizedTest
    @MethodSource("samples")
    fun `every reason swissknife declares is written and read back as itself`(sample: TestArgument<HttpReason>) {

        val json = serde.serialize(sample.value)

        assertThat(serde.deserialize(json)).isEqualTo(sample.value)
    }

    @ParameterizedTest
    @MethodSource("wireForms")
    fun `every reason swissknife declares keeps its promised wire form`(case: TestArgument<Pair<HttpReason, String>>) {

        val (reason, wireForm) = case.value

        val wire = serde.serialize(reason).toString()

        assertThat(JSONObject(wire).toMap()).isEqualTo(JSONObject(wireForm).toMap())
    }

    @Test
    fun `every reason swissknife declares has its promised wire form pinned`() {

        assertThat(wireFormsByReason.keys.map { it.javaClass }.toSet()).isEqualTo(HttpReason.samples.map { it.javaClass }.toSet())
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

            val json = serde.serialize(RequestBodyTooLarge(maximumSizeInBytes = 1024)).put("effect", "may-have-applied")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(HttpFailure.Refused.Unrecognised(reason = RequestBodyTooLarge.NAME.value, effect = Effect.MayHaveApplied, status = 413, fields = mapOf("maximum-size-in-bytes" to "1024")))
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

            val json = serde.serialize(RequestBodyTooLarge(maximumSizeInBytes = 1024)).put("status", 502)

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(RequestBodyTooLarge(maximumSizeInBytes = 1024))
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
        fun `facts the reader doesn't know beside a known reason's are ignored`() {

            val json = serde.serialize(RequestBodyTooLarge(maximumSizeInBytes = 1024)).put("limit-applies-to", "decompressed")

            val failure = serde.deserialize(json)

            assertThat(failure).isEqualTo(RequestBodyTooLarge(maximumSizeInBytes = 1024))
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
            "text" to JSONObject().put("maximum-size-in-bytes", "large"),
            "fractional" to JSONObject().put("maximum-size-in-bytes", 1.5),
            "zero" to JSONObject().put("maximum-size-in-bytes", 0),
            "beyond a long" to JSONObject("""{ "maximum-size-in-bytes": 1e400 }"""),
        )

        private fun hostileBodies() = parameterizedTestArguments(
            "empty" to "{}",
            "every common member of the wrong type" to """{ "type": 1, "reason": [], "status": "x", "effect": {} }""",
            "a huge status" to """{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 1e999999999, "effect": "not-applied" }""",
            "nested facts under a known code" to """{ "type": "/problems/failed", "reason": "x", "deep": { "a": [ { "b": [ 1, 2, { "c": null } ] } ] } }""",
            "a known reason with failures that aren't objects" to """{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ 1, "two" ] }""",
            "a known reason with a failure of an unknown problem" to """{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ { "location": "body", "name": "a", "expected": "object", "problem": "odd" } ] }""",
            "null members" to """{ "type": null, "reason": null, "status": null, "effect": null }""",
        )
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class WritingWhatItDoesNotKnow {

        @ParameterizedTest
        @MethodSource("undeclaredFailures")
        fun `a failure kept as sent is written and read back as itself`(failure: TestArgument<HttpFailure.Undeclared>) {

            val json = serde.serialize(failure.value)

            assertThat(serde.deserialize(json)).isEqualTo(failure.value)
        }

        private fun undeclaredFailures() = parameterizedTestArguments<HttpFailure.Undeclared>(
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

    private fun samples() = parameterizedTestArguments(*HttpReason.samples.map { it.reason.value to it }.toTypedArray())

    private fun wireForms() = parameterizedTestArguments(*wireFormsByReason.entries.map { (reason, wireForm) -> reason.reason.value to (reason to wireForm) }.toTypedArray())

    private val wireFormsByReason: Map<HttpReason, String> = HttpReason.samples.associateWith { sample ->
        when (sample) {
            is RequestBodyTooLarge -> """{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": ${sample.maximumSizeInBytes} }"""
            is InvalidRequest -> """{ "type": "/problems/refused", "reason": "http.invalid-request", "status": 400, "effect": "not-applied", "failures": [ { "location": "body", "name": "pagination", "expected": "object", "problem": "invalid" }, { "location": "query", "name": "count", "expected": "integer", "problem": "missing" } ] }"""
            else -> when (sample.reason.value) {
                "http.request-body-unreadable" -> """{ "type": "/problems/refused", "reason": "http.request-body-unreadable", "status": 400, "effect": "not-applied" }"""
                "http.request-body-timed-out" -> """{ "type": "/problems/refused", "reason": "http.request-body-timed-out", "status": 408, "effect": "not-applied" }"""
                "http.request-body-not-gzip" -> """{ "type": "/problems/refused", "reason": "http.request-body-not-gzip", "status": 400, "effect": "not-applied" }"""
                "http.unsupported-media-type" -> """{ "type": "/problems/refused", "reason": "http.unsupported-media-type", "status": 415, "effect": "not-applied" }"""
                "http.server-failed" -> """{ "type": "/problems/failed", "reason": "http.server-failed", "status": 500, "effect": "may-have-applied" }"""
                else -> error("No pinned wire form for ${sample.reason}")
            }
        }
    }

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
