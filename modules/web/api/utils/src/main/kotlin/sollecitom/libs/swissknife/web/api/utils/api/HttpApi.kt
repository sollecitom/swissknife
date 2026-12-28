package sollecitom.libs.swissknife.web.api.utils.api

import org.http4k.core.*
import org.http4k.routing.routes
import org.eclipse.jetty.server.ServerConnector
import org.http4k.server.Jetty
import org.http4k.server.asServer
import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.networking.Port
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.http4k.server.utils.SuspendingHttpHandler
import sollecitom.libs.swissknife.http4k.server.utils.asBlockingHandler
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint
import java.nio.channels.ServerSocketChannel

/** An HTTP server backed by Jetty with virtual threads, composing endpoints with request/response filters. */
class HttpApi(private val app: HttpHandler, private val requestedPort: RequestedPort) : Startable, Stoppable, HttpHandler {

    constructor(endpoints: Set<Endpoint>, requestedPort: RequestedPort, requestFilter: Filter = Filter.NoOp, responseFilter: Filter = Filter.NoOp) : this(app(endpoints, requestFilter, responseFilter), requestedPort)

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

    // The channel the server listens on while it runs, for tests checking how it was bound.
    internal val listeningChannel: ServerSocketChannel get() = checkNotNull((jetty.connectors.single() as ServerConnector).transport as ServerSocketChannel?) { "the server listens on no channel unless it's running" }

    private fun server(mainApp: SuspendingHttpHandler) = mainApp.asBlockingHandler().asServer(Jetty(requestedPort.value, jetty))

    companion object {

        private fun app(endpoints: Set<Endpoint>, requestFilter: Filter, responseFilter: Filter): HttpHandler = requestFilter.then(routes(*endpoints.map(Endpoint::route).toTypedArray())).withFilter(responseFilter)
    }
}
