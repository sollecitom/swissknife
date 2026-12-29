package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/** The server failed while handling the request, after it may have applied, so retrying without an idempotency key can apply it twice. */
data object ServerFailed : HttpFailure.Failed, HttpReason {

    override val reason = ReasonName("http.server-failed")
    override val status = Status.INTERNAL_SERVER_ERROR
    override val effect = Effect.MayHaveApplied
}

/** The [ServerFailed] failure. */
val HttpFailure.Failed.Companion.serverFailed: ServerFailed get() = ServerFailed
