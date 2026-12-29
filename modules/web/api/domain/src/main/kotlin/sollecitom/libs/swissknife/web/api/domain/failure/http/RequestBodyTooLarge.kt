package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName
import sollecitom.libs.swissknife.web.api.domain.failure.withControlCharactersEscaped

/** The request body is over [maximumSizeInBytes], as sent or once decompressed, as [measured] says. */
data class RequestBodyTooLarge(val maximumSizeInBytes: Long, val measured: Measured) : HttpFailure.Refused, HttpReason {

    init {
        require(maximumSizeInBytes > 0) { "The maximum size of a request body must be positive, but was $maximumSizeInBytes" }
    }

    override val reason get() = NAME
    override val status get() = Status.REQUEST_ENTITY_TOO_LARGE

    /** Which form of the body the limit was measured on. */
    sealed interface Measured {

        /** The body as it arrived, before any decompression. */
        data object AsSent : Measured

        /** The body once decompressed, so a small compressed body can still be over the limit. */
        data object Decompressed : Measured

        /** A measure this reader doesn't know, from a newer version, kept by its [name], so the failure keeps its reason. */
        class Unrecognised(val name: String) : Measured {

            override fun equals(other: Any?) = other is Unrecognised && name == other.name
            override fun hashCode() = name.hashCode()
            override fun toString() = "RequestBodyTooLarge.Measured.Unrecognised(name=${name.withControlCharactersEscaped()})"
        }
    }

    companion object {
        val NAME = ReasonName("http.request-body-too-large")
    }
}

/** Makes a [RequestBodyTooLarge]. */
fun HttpFailure.Refused.Companion.requestBodyTooLarge(maximumSizeInBytes: Long, measured: RequestBodyTooLarge.Measured): RequestBodyTooLarge = RequestBodyTooLarge(maximumSizeInBytes, measured)
