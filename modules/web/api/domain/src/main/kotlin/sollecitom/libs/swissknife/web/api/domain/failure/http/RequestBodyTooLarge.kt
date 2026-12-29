package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request body is over [maximumSizeInBytes], as sent or once decompressed, as [measured] says. */
data class RequestBodyTooLarge(val maximumSizeInBytes: Long, val measured: Measured) : HttpFailure.Refused, HttpReason {

    init {
        require(maximumSizeInBytes > 0) { "The maximum size of a request body must be positive, but was $maximumSizeInBytes" }
    }

    override val reason get() = NAME
    override val status get() = Status.REQUEST_ENTITY_TOO_LARGE

    /** Which form of the body the limit was measured on. */
    enum class Measured {

        /** The body as it arrived, before any decompression. */
        AsSent,

        /** The body once decompressed, so a small compressed body can still be over the limit. */
        Decompressed
    }

    companion object {
        val NAME = ReasonName("http.request-body-too-large")
    }
}

/** Makes a [RequestBodyTooLarge]. */
fun HttpFailure.Refused.Companion.requestBodyTooLarge(maximumSizeInBytes: Long, measured: RequestBodyTooLarge.Measured): RequestBodyTooLarge = RequestBodyTooLarge(maximumSizeInBytes, measured)
