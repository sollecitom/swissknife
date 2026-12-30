package sollecitom.libs.swissknife.pulsar.test.utils

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * A local endpoint that never completes a TCP handshake, so a connect to it hangs until the connecting side's own timeout: what proves a connection timeout reaches the socket.
 * No one mechanism does it on every platform. On Linux, a listening socket that's never accepted, with its backlog already full, makes the kernel drop further SYNs; on macOS
 * that's refused at once, but an unassigned loopback address (`127.0.0.2`) drops the SYN. It's checked first with a raw socket: a connect that completes or is refused within a
 * second fails the fixture, so a test can't pass for the wrong reason. Neither Toxiproxy, which accepts at once, nor a public unroutable address, which depends on the host's
 * network, can do this.
 */
class BlackHoleEndpoint private constructor(val host: String, val port: Int, private val resources: List<AutoCloseable>) : AutoCloseable {

    override fun close() = resources.forEach(AutoCloseable::close)

    companion object {

        fun open(): BlackHoleEndpoint {

            val endpoint = if (System.getProperty("os.name").lowercase().contains("mac")) unassignedLoopback() else fullBacklog()
            endpoint.checkItHangs()
            return endpoint
        }

        private fun unassignedLoopback() = BlackHoleEndpoint(host = "127.0.0.2", port = 6650, resources = emptyList())

        private fun fullBacklog(): BlackHoleEndpoint {

            val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
            val fillers = (1..BACKLOG_FILLERS).mapNotNull { filling(server) }
            return BlackHoleEndpoint(host = server.inetAddress.hostAddress, port = server.localPort, resources = fillers + server)
        }

        // A connection the never-accepting server queues; null once the queue is full and the kernel drops the SYN.
        private fun filling(server: ServerSocket): Socket? {

            val socket = Socket()
            return try {
                socket.connect(InetSocketAddress(server.inetAddress, server.localPort), CHECK_TIMEOUT_MILLIS)
                socket
            } catch (_: IOException) {
                socket.close()
                null
            }
        }

        private fun BlackHoleEndpoint.checkItHangs() {

            val outcome = Socket().use { probe ->
                try {
                    probe.connect(InetSocketAddress(host, port), CHECK_TIMEOUT_MILLIS)
                    "accepted a connection"
                } catch (_: SocketTimeoutException) {
                    return
                } catch (refused: IOException) {
                    "refused a connection at once ($refused)"
                }
            }
            close()
            error("The endpoint $host:$port $outcome, so it can't stand for one that never answers")
        }

        private const val CHECK_TIMEOUT_MILLIS = 1_000
        // A backlog of 1 admits a connection or two before the kernel starts dropping SYNs.
        private const val BACKLOG_FILLERS = 3
    }
}
