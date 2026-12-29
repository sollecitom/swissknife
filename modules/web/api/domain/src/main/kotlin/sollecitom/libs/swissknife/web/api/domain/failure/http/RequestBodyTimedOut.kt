package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request body stopped arriving before it was whole. */
data object RequestBodyTimedOut : HttpFailure.Refused, HttpReason {

    override val reason = ReasonName("http.request-body-timed-out")
    override val status = Status.REQUEST_TIMEOUT
}

/** The [RequestBodyTimedOut] refusal. */
val HttpFailure.Refused.Companion.requestBodyTimedOut: RequestBodyTimedOut get() = RequestBodyTimedOut
