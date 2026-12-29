package sollecitom.libs.swissknife.web.api.domain.failure.http

import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure

/**
 * The reasons swissknife declares for HTTP transport failures, each named `http.<reason>`.
 * Sealed, so every one lives in this package of this module, and the web API test utilities prove each one has a sample, which a part checks against the schema it publishes.
 */
sealed interface HttpReason : HttpFailure.Declared {

    companion object
}
