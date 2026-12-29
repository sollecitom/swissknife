package sollecitom.libs.swissknife.web.api.utils

import org.http4k.core.ContentType
import org.http4k.core.Response
import org.http4k.core.Status
import sollecitom.libs.swissknife.http4k.utils.body
import sollecitom.libs.swissknife.http4k.utils.bodyJsonObject
import sollecitom.libs.swissknife.http4k.utils.contentType
import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.json.utils.serde.JsonSerializer
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure

/** The media type of a failure body (RFC 9457). */
val ContentType.Companion.APPLICATION_PROBLEM_JSON: ContentType get() = ContentType("application/problem+json")

/**
 * The response answering [failure]: its status, `application/problem+json`, and the body [serializer] writes, which holds the failure's code, reason, effect and facts, never what the request held.
 * The serializer is the one with a codec for the failure's reason: `HttpFailure.jsonSerde` for swissknife's, or a part's own for the reasons it declares.
 */
fun Response.Companion.failure(failure: HttpFailure.Declared, serializer: JsonSerializer<HttpFailure>): Response = Response(failure.status).body(serializer.serialize(failure)).contentType(ContentType.APPLICATION_PROBLEM_JSON)

/**
 * A [failure] read from a response, beside the [status] the response arrived with.
 * RFC 9457 makes the body's own `status` member advisory: an intermediary can change the response's status, so the two can differ, and neither decides which failure it is.
 */
data class ReceivedHttpFailure(val failure: HttpFailure, val status: Status)

/**
 * The failure this response answers, read by [deserializer].
 * A body that isn't a JSON object, such as a proxy's or another framework's page, reads as a failure without a code (`about:blank`) that may have applied.
 */
fun Response.receivedFailure(deserializer: JsonDeserializer<HttpFailure>): ReceivedHttpFailure {

    val body = catchingFailures { bodyJsonObject() }.exceptionsOnly().getOrNull()
    val failure = body?.let(deserializer::deserialize) ?: HttpFailure.Unrecognised(type = HttpFailure.Unrecognised.ABOUT_BLANK, effect = Effect.MayHaveApplied, reason = null, status = null, fields = emptyMap())
    return ReceivedHttpFailure(failure = failure, status = status)
}
