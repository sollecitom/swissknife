package sollecitom.libs.swissknife.web.api.utils.filters

import sollecitom.libs.swissknife.http4k.utils.contentType
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import org.http4k.core.ContentType
import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.filter.ServerFilters

internal object CatchAndLogErrorsRequestFilter : Loggable() {

    operator fun invoke(): Filter = Filter { next ->
        { request ->
            catchingFailures { next(request) }.getOrElse { error ->
                logger.error(error) { "An error was caught while processing request ${request.method} ${request.uri.path}" }
                Response(Status.INTERNAL_SERVER_ERROR).contentType(ContentType.TEXT_PLAIN).body("Something went wrong on the server.")
            }
        }
    }
}

/** A filter that catches exceptions during request processing, logs them, and returns a 500 response. */
val ServerFilters.catchAndLogErrors: Filter get() = CatchAndLogErrorsRequestFilter()