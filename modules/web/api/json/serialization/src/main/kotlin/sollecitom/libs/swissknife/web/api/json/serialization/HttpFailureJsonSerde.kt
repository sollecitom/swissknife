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
 * Reading never fails on a JSON object; what it doesn't recognise reads as an `Unrecognised` case keeping what was sent:
 * 1. a `type` other than the four codes, or none (`about:blank`), reads as [HttpFailure.Unrecognised];
 * 2. a reason without a codec here, one sent under another code, one whose facts don't read, or one sent with an effect other than its own reads as its code's `Unrecognised` case; facts it doesn't know beside a known reason's are ignored, as RFC 9457 asks of clients;
 * 3. an `effect` it doesn't know, or none, reads as [Effect.MayHaveApplied], so a caller never assumes nothing happened;
 * 4. the `status` member is advisory (RFC 9457 §3.1.2), so it never decides the case.
 */
class HttpFailureJsonSerde(reasons: Set<HttpReasonJsonCodec<*>>) : JsonSerde<HttpFailure> {

    private val codecsByType: Map<Class<*>, HttpReasonJsonCodec<*>> = reasons.associateBy { it.type }
    private val codecsByName: Map<String, HttpReasonJsonCodec<*>> = reasons.associateBy { it.name.value }

    init {
        require(codecsByType.size == reasons.size) { "Each reason needs exactly one codec, but several codecs share a type: ${reasons.groupBy { it.type }.filterValues { it.size > 1 }.keys}" }
        require(codecsByName.size == reasons.size) { "Each reason name needs exactly one codec, but several codecs share a name: ${reasons.groupBy { it.name }.filterValues { it.size > 1 }.keys}" }
        reasons.forEach { codec -> requireNotNull(Code.ofOrNull(codec.type)) { "A reason belongs to exactly one code, but ${codec.type.name} doesn't" } }
    }

    override fun serialize(value: HttpFailure): JSONObject = when (value) {
        is HttpFailure.Declared -> value.declaredJson()
        is HttpFailure.Undeclared -> value.undeclaredJson()
        else -> error("A failure is either a declared reason or an undeclared one kept as sent, but ${value.javaClass.name} is neither")
    }

    override fun deserialize(value: JSONObject): HttpFailure {

        val type = value.getStringOrNull(TYPE) ?: HttpFailure.Unrecognised.ABOUT_BLANK
        val reason = value.getStringOrNull(REASON)
        val status = catchingFailures { value.getIntOrNull(STATUS) }.exceptionsOnly().getOrNull()
        val effect = value.getStringOrNull(EFFECT)?.let(::effectNamed) ?: Effect.MayHaveApplied
        val fields = value.keySet().filterNot { it in HttpFailure.CommonMembers.names }.associateWith { JSONObject.valueToString(value.opt(it)) }
        val code = Code.ofType(type) ?: return HttpFailure.Unrecognised(type = type, effect = effect, reason = reason, status = status, fields = fields)
        val codec = reason?.let(codecsByName::get)?.takeIf { Code.of(it.type) == code }
        val declared = codec?.let { catchingFailures { it.readFacts(value) }.exceptionsOnly().getOrNull() }?.takeIf { it.effect == effect }
        return declared ?: code.unrecognised(reason = reason, effect = effect, status = status, fields = fields)
    }

    private fun HttpFailure.Declared.declaredJson(): JSONObject {

        val codec = codecsByType[javaClass] ?: error("There's no codec for the reason $reason, of ${javaClass.name}")
        val json = JSONObject()
        @Suppress("UNCHECKED_CAST")
        val writer = codec as HttpReasonJsonCodec<HttpFailure.Declared>
        writer.writeFacts(this, json)
        check(json.keySet().none { it in HttpFailure.CommonMembers.names }) { "The codec of $reason wrote a member reserved for the common ones: ${json.keySet().filter { it in HttpFailure.CommonMembers.names }}" }
        return json.put(TYPE, Code.of(javaClass).type).put(REASON, reason.value).put(STATUS, status.code).put(EFFECT, effect.wireName)
    }

    private fun HttpFailure.Undeclared.undeclaredJson(): JSONObject {

        val json = JSONObject()
        fields.forEach { (name, text) -> json.put(name, JSONTokener(text).nextValue()) }
        val code = when (this) {
            is HttpFailure.Unrecognised -> type
            else -> Code.of(javaClass).type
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

        abstract fun unrecognised(reason: String?, effect: Effect, status: Int?, fields: Map<String, String>): HttpFailure.Undeclared

        companion object {

            fun ofType(type: String): Code? = entries.firstOrNull { it.type == type }

            fun of(failureClass: Class<*>): Code = ofOrNull(failureClass) ?: error("A failure belongs to exactly one code, but ${failureClass.name} doesn't")

            fun ofOrNull(failureClass: Class<*>): Code? = entries.singleOrNull { it.group.isAssignableFrom(failureClass) }
        }
    }
}

/** The serde of the reasons swissknife declares, for a service whose failures are only those. */
val HttpFailure.Companion.jsonSerde: JsonSerde<HttpFailure> get() = httpReasonsOnlyJsonSerde

private val httpReasonsOnlyJsonSerde = HttpFailureJsonSerde(HttpReason.jsonCodecs)

private val Effect.wireName: String
    get() = when (this) {
        Effect.Applied -> "applied"
        Effect.NotApplied -> "not-applied"
        Effect.MayHaveApplied -> "may-have-applied"
    }

private fun effectNamed(name: String): Effect? = Effect.entries.firstOrNull { it.wireName == name }
