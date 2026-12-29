package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request body couldn't be read whole: it was shorter than declared, or the connection failed while it was read. */
data object RequestBodyUnreadable : HttpFailure.Refused, HttpReason {

    override val reason = ReasonName("http.request-body-unreadable")
    override val status = Status.BAD_REQUEST
}

/** The [RequestBodyUnreadable] refusal. */
val HttpFailure.Refused.Companion.requestBodyUnreadable: RequestBodyUnreadable get() = RequestBodyUnreadable
