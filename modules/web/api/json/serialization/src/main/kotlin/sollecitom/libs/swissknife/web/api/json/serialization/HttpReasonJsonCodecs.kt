package sollecitom.libs.swissknife.web.api.json.serialization

import org.json.JSONArray
import org.json.JSONObject
import sollecitom.libs.swissknife.json.utils.getRequiredJSONArray
import sollecitom.libs.swissknife.json.utils.getRequiredLong
import sollecitom.libs.swissknife.json.utils.getRequiredString
import sollecitom.libs.swissknife.web.api.domain.failure.http.HttpReason
import sollecitom.libs.swissknife.web.api.domain.failure.http.InvalidRequest
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyNotGzip
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTimedOut
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyUnreadable
import sollecitom.libs.swissknife.web.api.domain.failure.http.ServerFailed
import sollecitom.libs.swissknife.web.api.domain.failure.http.UnsupportedMediaType

/** The codecs of the reasons swissknife declares. */
val HttpReason.Companion.jsonCodecs: Set<HttpReasonJsonCodec<*>>
    get() = setOf(
        RequestBodyTooLargeJsonCodec,
        HttpReasonJsonCodec.withoutFacts(RequestBodyUnreadable),
        HttpReasonJsonCodec.withoutFacts(RequestBodyTimedOut),
        HttpReasonJsonCodec.withoutFacts(RequestBodyNotGzip),
        InvalidRequestJsonCodec,
        HttpReasonJsonCodec.withoutFacts(UnsupportedMediaType),
        HttpReasonJsonCodec.withoutFacts(ServerFailed),
    )

private object RequestBodyTooLargeJsonCodec : HttpReasonJsonCodec<RequestBodyTooLarge> {

    private const val MAXIMUM_SIZE_IN_BYTES = "maximum-size-in-bytes"

    override val type = RequestBodyTooLarge::class.java
    override val name = RequestBodyTooLarge.NAME

    override fun writeFacts(reason: RequestBodyTooLarge, facts: JSONObject) {
        facts.put(MAXIMUM_SIZE_IN_BYTES, reason.maximumSizeInBytes)
    }

    override fun readFacts(facts: JSONObject) = RequestBodyTooLarge(maximumSizeInBytes = facts.getRequiredLong(MAXIMUM_SIZE_IN_BYTES))
}

private object InvalidRequestJsonCodec : HttpReasonJsonCodec<InvalidRequest> {

    private const val FAILURES = "failures"
    private const val LOCATION = "location"
    private const val PART_NAME = "name"
    private const val EXPECTED = "expected"
    private const val PROBLEM = "problem"

    override val type = InvalidRequest::class.java
    override val name = InvalidRequest.NAME

    override fun writeFacts(reason: InvalidRequest, facts: JSONObject) {
        facts.put(FAILURES, reason.failures.fold(JSONArray()) { failures, failure -> failures.put(failure.json()) })
    }

    override fun readFacts(facts: JSONObject) = InvalidRequest(failures = facts.getRequiredJSONArray(FAILURES).map { (it as JSONObject).failure() })

    private fun InvalidRequest.Failure.json() = JSONObject().put(LOCATION, location).put(PART_NAME, name).put(EXPECTED, expected).put(PROBLEM, problem.wireName)

    private fun JSONObject.failure() = InvalidRequest.Failure(location = getRequiredString(LOCATION), name = getRequiredString(PART_NAME), expected = getRequiredString(EXPECTED), problem = getRequiredString(PROBLEM).let(::problemNamed))

    private val InvalidRequest.Failure.Problem.wireName: String
        get() = when (this) {
            InvalidRequest.Failure.Problem.Missing -> "missing"
            InvalidRequest.Failure.Problem.Invalid -> "invalid"
        }

    private fun problemNamed(name: String) = InvalidRequest.Failure.Problem.entries.firstOrNull { it.wireName == name } ?: throw IllegalArgumentException("Unknown invalid request problem '$name'")
}
