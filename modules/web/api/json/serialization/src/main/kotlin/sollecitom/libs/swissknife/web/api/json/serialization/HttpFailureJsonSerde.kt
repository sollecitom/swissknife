package sollecitom.libs.swissknife.web.api.json.serialization

import org.json.JSONObject
import org.json.JSONTokener
import sollecitom.libs.swissknife.json.utils.getIntOrNull
import sollecitom.libs.swissknife.json.utils.getStringOrNull
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure.CommonMembers.EFFECT
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure.CommonMembers.REASON
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure.CommonMembers.STATUS
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure.CommonMembers.TYPE
import sollecitom.libs.swissknife.web.api.domain.failure.http.HttpReason

/**
 * Writes and reads [HttpFailure]s as `application/problem+json` bodies (RFC 9457), declared reasons by the codecs in [reasons].
 *
 * Reading is lenient and never fails on a JSON object, and validates against no schema; what it doesn't recognise reads as an `Unrecognised` case keeping what was sent:
 * 1. a `type` other than the four codes, or none (`about:blank`), reads as [HttpFailure.Unrecognised];
 * 2. a reason without a codec here, one sent under another code, one whose facts don't read, or one sent with an effect other than its own reads as its code's `Unrecognised` case; facts it doesn't know beside a known reason's are ignored, as RFC 9457 asks of clients;
 * 3. whether anything changed is read from the `effect` member only: one it doesn't know, or none, reads as [Effect.MayHaveApplied], so a caller never assumes nothing happened;
 * 4. the `status` member is advisory (RFC 9457 §3.1.2), so it never decides the case, and only a JSON number is kept: a string, even `"413"`, is ignored, as RFC 9457 §3.1 types the member as a number.
 */
class HttpFailureJsonSerde(reasons: Set<HttpReasonJsonCodec<*>>) : JsonSerde<HttpFailure> {

    private val codecsByType: Map<Class<*>, HttpReasonJsonCodec<*>> = reasons.associateBy { it.type }
    private val codecsByName: Map<String, HttpReasonJsonCodec<*>> = reasons.associateBy { it.name.value }

    init {
        require(codecsByType.size == reasons.size) { "Each reason needs exactly one codec, but several codecs share a type: ${reasons.groupBy { it.type }.filterValues { it.size > 1 }.keys}" }
        require(codecsByName.size == reasons.size) { "Each reason name needs exactly one codec, but several codecs share a name: ${reasons.groupBy { it.name }.filterValues { it.size > 1 }.keys}" }
        reasons.forEach { codec -> requireNotNull(Code.ofOrNull(codec.type)) { "A reason is a failure of exactly one code, but ${codec.type.name} isn't" } }
    }

    // A failure that isn't kept as sent is written by the codec of its class, which is a declared reason's.
    override fun serialize(value: HttpFailure): JSONObject = if (value is HttpFailure.Undeclared) value.undeclaredJson() else value.declaredJson()

    override fun deserialize(value: JSONObject): HttpFailure {

        val type = value.getStringOrNull(TYPE) ?: HttpFailure.Unrecognised.ABOUT_BLANK
        val reason = value.getStringOrNull(REASON)
        val status = value.statusOrNull()
        val effect = value.getStringOrNull(EFFECT)?.let(::effectNamed) ?: Effect.MayHaveApplied
        val fields = value.keySet().filterNot { it in HttpFailure.CommonMembers.names }.associateWith { JSONObject.valueToString(value.opt(it)) }
        val code = Code.ofType(type) ?: return HttpFailure.Unrecognised(type = type, effect = effect, reason = reason, status = status, fields = fields)
        val codec = reason?.let(codecsByName::get)?.takeIf { Code.of(it.type) == code }
        val declared = codec?.let { catchingFailures { it.readFacts(value) as HttpFailure }.exceptionsOnly().getOrNull() }?.takeIf { it.effect == effect }
        return declared ?: code.unrecognised(reason = reason, effect = effect, status = status, fields = fields)
    }

    // Only a JSON number: parsing a long string of digits as a number takes time growing with its square.
    private fun JSONObject.statusOrNull(): Int? = if (opt(STATUS) is Number) catchingFailures { getIntOrNull(STATUS) }.exceptionsOnly().getOrNull() else null

    private fun HttpFailure.declaredJson(): JSONObject {

        val codec = codecsByType[javaClass] ?: error("There's no codec for ${javaClass.name}: a failure is either a declared reason with a codec here, or one kept as sent")
        val declared = this as HttpFailure.Declared
        val json = JSONObject()
        @Suppress("UNCHECKED_CAST")
        val writer = codec as HttpReasonJsonCodec<HttpFailure.Declared>
        writer.writeFacts(declared, json)
        check(json.keySet().none { it in HttpFailure.CommonMembers.names }) { "The codec of ${declared.reason} wrote a member reserved for the common ones: ${json.keySet().filter { it in HttpFailure.CommonMembers.names }}" }
        return json.put(TYPE, Code.of(javaClass).type).put(REASON, declared.reason.value).put(STATUS, declared.status.code).put(EFFECT, effect.wireName)
    }

    private fun HttpFailure.Undeclared.undeclaredJson(): JSONObject {

        val json = JSONObject()
        fields.forEach { (name, text) -> json.put(name, JSONTokener(text).nextValue()) }
        val (code, effect) = when (this) {
            is HttpFailure.Unrecognised -> type to this.effect
            is HttpFailure.Refused.Unrecognised -> Code.Refused.type to this.effect
            is HttpFailure.Missing.Unrecognised -> Code.Missing.type to this.effect
            is HttpFailure.Unavailable.Unrecognised -> Code.Unavailable.type to this.effect
            is HttpFailure.Failed.Unrecognised -> Code.Failed.type to this.effect
        }
        json.put(TYPE, code).put(EFFECT, effect.wireName)
        reason?.let { json.put(REASON, it) }
        status?.let { json.put(STATUS, it) }
        return json
    }

    /** The codes, each the `type` its failures are written with and the group its reasons belong to. */
    private enum class Code(val type: String, val group: Class<out HttpFailure>) {

        Refused("/problems/refused", HttpFailure.Refused::class.java) {
            override fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>) = HttpFailure.Refused.Unrecognised(reason, effect, status, fields)
        },
        Missing("/problems/missing", HttpFailure.Missing::class.java) {
            override fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>) = HttpFailure.Missing.Unrecognised(reason, effect, status, fields)
        },
        Unavailable("/problems/unavailable", HttpFailure.Unavailable::class.java) {
            override fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>) = HttpFailure.Unavailable.Unrecognised(reason, effect, status, fields)
        },
        Failed("/problems/failed", HttpFailure.Failed::class.java) {
            override fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>) = HttpFailure.Failed.Unrecognised(reason, effect, status, fields)
        };

        abstract fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>): HttpFailure

        companion object {

            fun ofType(type: String): Code? = entries.firstOrNull { it.type == type }

            fun of(failureClass: Class<*>): Code = ofOrNull(failureClass) ?: error("A failure belongs to exactly one code, but ${failureClass.name} doesn't")

            fun ofOrNull(failureClass: Class<*>): Code? = entries.singleOrNull { it.group.isAssignableFrom(failureClass) }
        }
    }
}

/** The serde of the reasons swissknife declares, and only those: a part declaring reasons of its own builds an [HttpFailureJsonSerde] with its codecs added. */
val HttpFailure.Companion.httpReasonsJsonSerde: JsonSerde<HttpFailure> get() = httpReasonsOnlyJsonSerde

private val httpReasonsOnlyJsonSerde = HttpFailureJsonSerde(HttpReason.jsonCodecs)

private val Effect.wireName: String
    get() = when (this) {
        Effect.Applied -> "applied"
        Effect.NotApplied -> "not-applied"
        Effect.MayHaveApplied -> "may-have-applied"
    }

private fun effectNamed(name: String): Effect? = Effect.entries.firstOrNull { it.wireName == name }
