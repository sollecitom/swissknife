package sollecitom.libs.swissknife.sql.postgres.connection

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

/** A server on loopback that accepts every connection and never sends a byte, as a host that stopped answering does. */
internal class SilentServer : AutoCloseable {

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
}

/**
 * A relay on loopback in front of [target]: it passes on what clients send at once, and what the target answers as [answering] says, so a test can make a server slow or make it trickle.
 * [openConnections] counts the client connections still open, so a test sees when a client gives up on one.
 */
internal class LoopbackRelay(private val target: InetSocketAddress) : AutoCloseable {

    private val server = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    /** How the target's answers reach clients from now on. */
    @Volatile
    var answering: Answering = Answering.AtOnce

    /** The address to connect to, as a URL's host and port. */
    val address = "${server.inetAddress.hostAddress}:${server.localPort}"

    /** How many client connections are open. */
    val openConnections: Int get() = clients.count { !it.isClosed }

    init {
        Thread.ofVirtual().name("loopback-relay").start {
            while (!server.isClosed) {
                acceptingUntilClosed { relay(server.accept()) }
            }
        }
    }

    override fun close() {

        server.close()
        sockets.forEach(Socket::close)
    }

    private fun relay(client: Socket) {

        val upstream = Socket(target.address, target.port)
        sockets += listOf(client, upstream)
        clients += client
        Thread.ofVirtual().start { pump(client.inputStream, upstream.outputStream, closing = listOf(client, upstream), paced = false) }
        Thread.ofVirtual().start { pump(upstream.inputStream, client.outputStream, closing = listOf(client, upstream), paced = true) }
    }

    // Copies [input] to [output], as [answering] says when [paced], until either end closes, then closes both connections, so the other side sees the end too.
    private fun pump(input: InputStream, output: OutputStream, closing: List<Socket>, paced: Boolean) {

        try {
            var first = true
            while (true) {
                val next = input.read()
                if (next < 0) { break }
                val pace = if (paced) answering else Answering.AtOnce
                when (pace) {
                    Answering.AtOnce -> Unit
                    is Answering.FirstBytesAfter -> if (first) { Thread.sleep(pace.delay.inWholeMilliseconds) }
                    is Answering.Trickling -> Thread.sleep(pace.interval.inWholeMilliseconds)
                }
                first = false
                output.write(next)
                if (pace is Answering.Trickling || input.available() == 0) { output.flush() }
            }
        } catch (_: IOException) {
            // One end closed: the relay ends this connection.
        } finally {
            closing.forEach(Socket::close)
        }
    }

    /** How the target's answers reach clients. */
    sealed interface Answering {

        /** As they arrive. */
        data object AtOnce : Answering

        /** The first byte of each connection's answers after [delay], the rest as they arrive. */
        data class FirstBytesAfter(val delay: Duration) : Answering

        /** One byte every [interval], so each read gets something soon while the whole answer takes long. */
        data class Trickling(val interval: Duration) : Answering
    }
}

// Runs [accept], ending quietly when closing the server ends the wait for a connection.
private fun acceptingUntilClosed(accept: () -> Unit) {

    try {
        accept()
    } catch (_: IOException) {
        // The server closed.
    }
}

// How many connections a test double's server queues before accepting them.
private const val BACKLOG = 50
