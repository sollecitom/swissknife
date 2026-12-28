package sollecitom.libs.swissknife.web.api.utils.api

import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.eclipse.jetty.util.thread.QueuedThreadPool
import org.http4k.server.ConnectorBuilder
import org.http4k.server.Jetty
import org.http4k.server.ServerConfig
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor

/**
 * A Jetty server on virtual threads, listening on every address on [port].
 * On a random port it never shares the address: on macOS, sharing lets the kernel hand out a port another process listens on at loopback, and that process, not this server, then answers whoever calls this server at `localhost`.
 * A specified port keeps sharing, so a restarted server can bind it while connections from its previous run linger.
 */
fun jettyLoomServer(port: RequestedPort): ServerConfig = Jetty(port.value, Server(QueuedThreadPool().apply { virtualThreadsExecutor = newVirtualThreadPerTaskExecutor() }).apply { addConnector(httpConnector(port)(this)) })

internal fun httpConnector(port: RequestedPort): ConnectorBuilder = { server -> ServerConnector(server).apply { this.port = port.value; reuseAddress = port.isSpecified() } }
