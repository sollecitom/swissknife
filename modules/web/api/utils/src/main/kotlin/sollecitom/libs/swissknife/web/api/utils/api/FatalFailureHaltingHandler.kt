package sollecitom.libs.swissknife.web.api.utils.api

import org.eclipse.jetty.server.Handler
import org.eclipse.jetty.server.Request
import org.eclipse.jetty.server.Response
import org.eclipse.jetty.util.Callback
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.kotlin.failure.policy.isFatal
import sollecitom.libs.swissknife.kotlin.failure.policy.rethrowingAfter

/**
 * The outermost handler of an [HttpApi]'s server: a fatal failure coming out of a request goes to [halter], naming the request's method and path (never its query, which can carry secrets), then on to Jetty unchanged, which answers the request as it would have.
 * http4k's handler runs the filters, the routes and the copy of the body within [handle], so every fatal failure while serving a request comes out here, whether the response was committed or not.
 * A failure of the halt itself is suppressed onto the fatal failure, never put in its place.
 */
internal class FatalFailureHaltingHandler(handler: Handler, private val halter: ProcessHalter) : Handler.Wrapper(handler) {

    override fun handle(request: Request, response: Response, callback: Callback): Boolean = rethrowingAfter({ failure -> if (failure.isFatal) halter.halt(failure, request.servingCircumstancesOrFallback()) }) {
        super.handle(request, response, callback)
    }

    // The one catch-all on this path: the halt must run whatever describing the request throws, so a failure to describe it falls back to a fixed description.
    private fun Request.servingCircumstancesOrFallback(): String = try {
        "serving $method ${httpURI.path}"
    } catch (_: Throwable) {
        FALLBACK_CIRCUMSTANCES
    }

    companion object {
        /** What the halt names when the request can't be described. */
        const val FALLBACK_CIRCUMSTANCES = "serving a request"
    }
}
