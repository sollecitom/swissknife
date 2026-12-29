package sollecitom.libs.swissknife.test.utils.network

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/** A server on loopback that accepts every connection and never sends a byte, as a host that stopped answering does. */
class SilentServer : AutoCloseable {

    private val server = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
    private val accepted = ConcurrentHashMap.newKeySet<Socket>()

    /** The address to connect to, as a URL's host and port. */
    val address = "${server.inetAddress.hostAddress}:${server.localPort}"

    init {
        Thread.ofVirtual().name("silent-server").start {
            while (!server.isClosed) {
                acceptingUntilClosed { accepted += server.accept() }
            }
        }
    }

    override fun close() {

        server.close()
        accepted.forEach(Socket::close)
    }

    companion object
}

// Runs [accept], ending quietly when closing the server ends the wait for a connection.
internal fun acceptingUntilClosed(accept: () -> Unit) {

    try {
        accept()
    } catch (_: IOException) {
        // The server closed.
    }
}

// How many connections a test double's server queues before accepting them.
internal const val BACKLOG = 50
