package sollecitom.libs.swissknife.web.api.utils.filters

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.serverFailed
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde
import sollecitom.libs.swissknife.web.api.utils.failure
import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.filter.ServerFilters

internal object CatchAndLogErrorsRequestFilter : Loggable() {

    operator fun invoke(): Filter = Filter { next ->
        { request ->
            catchingFailures { next(request) }.getOrElse { error ->
                logger.error(error) { "An error was caught while processing request ${request.method} ${request.uri.path}" }
                Response.failure(HttpFailure.Failed.serverFailed, HttpFailure.httpReasonsJsonSerde)
            }
        }
    }
}

/** A filter that catches exceptions during request processing, logs them, and answers 500 with the `http.server-failed` failure, which may have applied. */
val ServerFilters.catchAndLogErrors: Filter get() = CatchAndLogErrorsRequestFilter()