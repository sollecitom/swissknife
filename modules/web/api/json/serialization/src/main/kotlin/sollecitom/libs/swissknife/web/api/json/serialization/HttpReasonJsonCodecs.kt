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
    private const val MEASURED = "measured"

    override val type = RequestBodyTooLarge::class.java
    override val name = RequestBodyTooLarge.NAME

    override fun writeFacts(reason: RequestBodyTooLarge, facts: JSONObject) {
        facts.put(MAXIMUM_SIZE_IN_BYTES, reason.maximumSizeInBytes).put(MEASURED, reason.measured.wireName)
    }

    // Only a JSON number: parsing a long string of digits as a number takes time growing with its square.
    override fun readFacts(facts: JSONObject): RequestBodyTooLarge {

        require(facts.opt(MAXIMUM_SIZE_IN_BYTES) is Number) { "The maximum size of a request body must be a JSON number" }
        return RequestBodyTooLarge(maximumSizeInBytes = facts.getRequiredLong(MAXIMUM_SIZE_IN_BYTES), measured = facts.getRequiredString(MEASURED).let(::measuredNamed))
    }

    private val RequestBodyTooLarge.Measured.wireName: String
        get() = when (this) {
            RequestBodyTooLarge.Measured.AsSent -> AS_SENT
            RequestBodyTooLarge.Measured.Decompressed -> DECOMPRESSED
            is RequestBodyTooLarge.Measured.Unrecognised -> throw IllegalArgumentException("A measure the reader didn't know is kept for reading only, and never written: the published schema refuses it")
        }

    // A measure from a newer version keeps the reason readable.
    private fun measuredNamed(name: String) = when (name) {
        AS_SENT -> RequestBodyTooLarge.Measured.AsSent
        DECOMPRESSED -> RequestBodyTooLarge.Measured.Decompressed
        else -> RequestBodyTooLarge.Measured.Unrecognised(name)
    }

    private const val AS_SENT = "as-sent"
    private const val DECOMPRESSED = "decompressed"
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
            InvalidRequest.Failure.Problem.Missing -> MISSING
            InvalidRequest.Failure.Problem.Invalid -> INVALID
            is InvalidRequest.Failure.Problem.Unrecognised -> throw IllegalArgumentException("A problem the reader didn't know is kept for reading only, and never written: the published schema refuses it")
        }

    // A problem from a newer version keeps the failure, and so the reason, readable.
    private fun problemNamed(name: String) = when (name) {
        MISSING -> InvalidRequest.Failure.Problem.Missing
        INVALID -> InvalidRequest.Failure.Problem.Invalid
        else -> InvalidRequest.Failure.Problem.Unrecognised(name)
    }

    private const val MISSING = "missing"
    private const val INVALID = "invalid"
}
