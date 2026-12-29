package sollecitom.libs.swissknife.web.api.utils

import org.http4k.core.ContentType
import org.http4k.core.Response
import org.http4k.core.Status
import org.json.JSONObject
import sollecitom.libs.swissknife.http4k.utils.body
import sollecitom.libs.swissknife.http4k.utils.contentType
import sollecitom.libs.swissknife.json.parsing.parse
import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.json.utils.serde.JsonSerializer
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure

/** The media type of a failure body (RFC 9457). */
val ContentType.Companion.APPLICATION_PROBLEM_JSON: ContentType get() = ContentType("application/problem+json")

/** The largest failure body [receivedFailure] reads, in bytes; a longer one reads as a failure without a code. */
const val MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES = 65_536

/**
 * The response answering [failure]: its status, `application/problem+json`, and the body [serializer] writes, which holds the failure's code, reason, effect and facts, never what the request held.
 * The serializer is the one with a codec for the failure's reason: `HttpFailure.httpReasonsJsonSerde` for swissknife's, or a part's own for the reasons it declares.
 */
fun <FAILURE> Response.Companion.failure(failure: FAILURE, serializer: JsonSerializer<HttpFailure>): Response where FAILURE : HttpFailure, FAILURE : HttpFailure.Declared = Response(failure.status).body(serializer.serialize(failure)).contentType(ContentType.APPLICATION_PROBLEM_JSON)

/**
 * A [failure] read from a response, beside the [status] the response arrived with.
 * RFC 9457 makes the body's own `status` member advisory: an intermediary can change the response's status, so the two can differ, and neither decides which failure it is.
 */
data class ReceivedHttpFailure(val failure: HttpFailure, val status: Status)

/**
 * The failure this response answers, read by [deserializer], which works for any part's serde.
 * Only an `application/problem+json` body of at most [MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES] is read for a code and an effect. Any other answer, such as a proxy's or another framework's page, a longer body, or one that isn't a JSON object, reads as a failure without a code (`about:blank`) that may have applied, with no fields.
 */
fun Response.receivedFailure(deserializer: JsonDeserializer<HttpFailure>): ReceivedHttpFailure {

    val body = if (isProblemJson()) boundedBodyJsonObjectOrNull() else null
    val failure = body?.let(deserializer::deserialize) ?: HttpFailure.Unrecognised(type = HttpFailure.Unrecognised.ABOUT_BLANK, effect = Effect.MayHaveApplied, reason = null, status = null, fields = emptyMap())
    return ReceivedHttpFailure(failure = failure, status = status)
}

private fun Response.isProblemJson() = header("Content-Type")?.substringBefore(';')?.trim()?.equals(ContentType.APPLICATION_PROBLEM_JSON.value, ignoreCase = true) == true

private fun Response.boundedBodyJsonObjectOrNull(): JSONObject? = catchingFailures {
    val bytes = body.stream.use { it.readNBytes(MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES + 1) }
    if (bytes.size > MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES) null else JSONObject.parse(bytes)
}.exceptionsOnly().getOrNull()
