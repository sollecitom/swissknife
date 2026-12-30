package sollecitom.libs.swissknife.web.api.utils.api

import org.eclipse.jetty.server.HttpConfiguration
import org.eclipse.jetty.server.HttpConnectionFactory
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.eclipse.jetty.util.thread.QueuedThreadPool
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor

/**
 * A Jetty server on virtual threads, listening on every address on [port].
 * It never names its version (no `Server` header), and answers the errors Jetty raises itself through [ProblemJsonErrorHandler], never Jetty's own page.
 * On a random port it never shares the address: on macOS, sharing lets the kernel hand out a port another process listens on at loopback, and that process, not this server, then answers whoever calls this server at `localhost`.
 * A specified port keeps sharing, so a restarted server can bind it while connections from its previous run linger; so on macOS a loopback listener on that same port can still shadow it.
 */
internal fun jettyLoomServer(port: RequestedPort): Server = Server(QueuedThreadPool().apply { virtualThreadsExecutor = newVirtualThreadPerTaskExecutor() }).apply {
    errorHandler = ProblemJsonErrorHandler
    addConnector(ServerConnector(this, HttpConnectionFactory(HttpConfiguration().apply { sendServerVersion = false })).apply {
        this.port = port.value
        reuseAddress = port.isSpecified()
    })
}
