package sollecitom.libs.swissknife.web.api.test.utils

import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.HttpReason
import sollecitom.libs.swissknife.web.api.domain.failure.http.InvalidRequest
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.invalidRequest
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyNotGzip
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyTimedOut
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyUnreadable
import sollecitom.libs.swissknife.web.api.domain.failure.http.serverFailed
import sollecitom.libs.swissknife.web.api.domain.failure.http.unsupportedMediaType

/**
 * One sample of every reason swissknife declares, so a part can check each against the schema it publishes; this module's tests fail when a reason has no sample.
 * Each sample carries facts wherever its reason has them, and is a failure of its reason's code too.
 */
val HttpReason.Companion.samples: Set<HttpReason>
    get() = setOf(
        HttpFailure.Refused.requestBodyTooLarge(maximumSizeInBytes = 1_048_576, measured = RequestBodyTooLarge.Measured.Decompressed),
        HttpFailure.Refused.requestBodyUnreadable,
        HttpFailure.Refused.requestBodyTimedOut,
        HttpFailure.Refused.requestBodyNotGzip,
        HttpFailure.Refused.invalidRequest(
            failures = listOf(
                InvalidRequest.Failure(location = "body", name = "pagination", expected = "object", problem = InvalidRequest.Failure.Problem.Invalid),
                InvalidRequest.Failure(location = "query", name = "count", expected = "integer", problem = InvalidRequest.Failure.Problem.Missing),
            )
        ),
        HttpFailure.Refused.unsupportedMediaType,
        HttpFailure.Failed.serverFailed,
    )
