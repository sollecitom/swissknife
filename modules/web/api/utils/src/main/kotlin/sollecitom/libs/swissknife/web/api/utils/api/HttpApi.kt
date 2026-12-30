package sollecitom.libs.swissknife.web.api.utils.api

import org.http4k.core.*
import org.http4k.routing.routes
import org.eclipse.jetty.server.Handler
import org.eclipse.jetty.server.ServerConnector
import org.http4k.server.Jetty
import org.http4k.server.asServer
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.networking.Port
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.http4k.server.utils.SuspendingHttpHandler
import sollecitom.libs.swissknife.http4k.server.utils.asBlockingHandler
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint
import sollecitom.libs.swissknife.web.api.utils.filters.RequestBodySizeLimit
import java.nio.channels.ServerSocketChannel

/**
 * An HTTP server backed by Jetty with virtual threads, composing endpoints with request/response filters.
 * Before any filter, it answers 413 to a request whose body is over `maximumRequestBodySize` bytes, which must be within [acceptedRequestBodySizes], so no filter chain can leave the limit out.
 * For the same reason, it answers 400 to a body that can't be read whole, or 408 when the body stopped arriving. The trade-off is that `requestFilter` never sees these 413, 400 and 408 answers, so it doesn't log or time them; `responseFilter` still sees them.
 * A fatal failure while serving a request, which Jetty would otherwise catch and keep serving after, goes to [halter], naming the request's method and path; Jetty then answers the request as it would have. The halter is required, so no server can leave it out.
 */
class HttpApi internal constructor(private val app: HttpHandler, private val requestedPort: RequestedPort, private val halter: ProcessHalter) : Startable, Stoppable, HttpHandler {

    constructor(endpoints: Set<Endpoint>, requestedPort: RequestedPort, maximumRequestBodySize: Long, halter: ProcessHalter, requestFilter: Filter = Filter.NoOp, responseFilter: Filter = Filter.NoOp) : this(app(endpoints, maximumRequestBodySize, requestFilter, responseFilter), requestedPort, halter)

    private val jetty = jettyLoomServer(requestedPort)
    private val server = server(app)
    val port: Port get() = server.port().let(::Port)

    override fun invoke(request: Request) = app(request)

    override suspend fun start() {
        server.start()
    }

    override suspend fun stop() {
        server.stop()
    }

    // Whether the server has begun stopping, for tests waiting on a stop in progress.
    internal val isStopping: Boolean get() = jetty.isStopping

    // The server's outermost handler, for tests checking what wraps everything else.
    internal val jettyHandler: Handler? get() = jetty.handler

    // The channel the server listens on while it runs, for tests checking how it was bound.
    internal val listeningChannel: ServerSocketChannel get() = checkNotNull((jetty.connectors.single() as ServerConnector).transport as ServerSocketChannel?) { "the server listens on no channel unless it's running" }

    // http4k puts its handler in the server when it builds it, so the halting handler wraps whatever it put there, outside everything it installed.
    private fun server(mainApp: SuspendingHttpHandler) = mainApp.asBlockingHandler().asServer(Jetty(requestedPort.value, jetty)).also { jetty.handler = FatalFailureHaltingHandler(jetty.handler, halter) }

    companion object {

        private fun app(endpoints: Set<Endpoint>, maximumRequestBodySize: Long, requestFilter: Filter, responseFilter: Filter): HttpHandler = RequestBodySizeLimit(maximumRequestBodySize).then(requestFilter).then(routes(*endpoints.map(Endpoint::route).toTypedArray())).withFilter(responseFilter)
    }
}
