package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request's content type isn't one the operation accepts. */
data object UnsupportedMediaType : HttpFailure.Refused, HttpReason {

    override val reason = ReasonName("http.unsupported-media-type")
    override val status = Status.UNSUPPORTED_MEDIA_TYPE
}

/** The [UnsupportedMediaType] refusal. */
val HttpFailure.Refused.Companion.unsupportedMediaType: UnsupportedMediaType get() = UnsupportedMediaType
