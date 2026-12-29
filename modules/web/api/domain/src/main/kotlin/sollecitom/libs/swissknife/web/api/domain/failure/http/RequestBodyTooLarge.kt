package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request body is over [maximumSizeInBytes], as sent or once decompressed. */
data class RequestBodyTooLarge(val maximumSizeInBytes: Long) : HttpFailure.Refused, HttpReason {

    init {
        require(maximumSizeInBytes > 0) { "The maximum size of a request body must be positive, but was $maximumSizeInBytes" }
    }

    override val reason get() = NAME
    override val status get() = Status.REQUEST_ENTITY_TOO_LARGE

    companion object {
        val NAME = ReasonName("http.request-body-too-large")
    }
}

/** Makes a [RequestBodyTooLarge]. */
fun HttpFailure.Refused.Companion.requestBodyTooLarge(maximumSizeInBytes: Long): RequestBodyTooLarge = RequestBodyTooLarge(maximumSizeInBytes)
