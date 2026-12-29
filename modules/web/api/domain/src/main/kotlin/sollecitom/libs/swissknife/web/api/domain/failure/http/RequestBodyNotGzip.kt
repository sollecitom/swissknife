package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The request body is marked as gzip, but isn't one well-formed gzip member. */
data object RequestBodyNotGzip : HttpFailure.Refused, HttpReason {

    override val reason = ReasonName("http.request-body-not-gzip")
    override val status = Status.BAD_REQUEST
}

/** The [RequestBodyNotGzip] refusal. */
val HttpFailure.Refused.Companion.requestBodyNotGzip: RequestBodyNotGzip get() = RequestBodyNotGzip
