package sollecitom.libs.swissknife.test.utils.network

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A relay on loopback in front of [target], so a test can make a server slow, trickling or silent, or cut its connections, without a proxy of its own to run.
 * What clients send reaches the target as [sending] says, and what the target answers reaches clients as [answering] says; both apply from the next bytes on.
 * [openConnections] counts the client connections still open, so a test sees when a client gives up on one.
 */
class LoopbackRelay(private val target: InetSocketAddress) : AutoCloseable {

    private val server = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
    private val connections = ConcurrentHashMap.newKeySet<Socket>()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    /** How what clients send reaches the target from now on. */
    @Volatile
    var sending: Pace = Pace.AtOnce

    /** How what the target answers reaches clients from now on. */
    @Volatile
    var answering: Pace = Pace.AtOnce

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

    /** Closes every connection through the relay at once, as a network failure does, and keeps relaying new ones. */
    fun cutConnections() {

        connections.forEach(Socket::close)
    }

    override fun close() {

        server.close()
        cutConnections()
    }

    private fun relay(client: Socket) {

        // A target that refuses the connection closes the client's at once, as a refused connection looks to it.
        val upstream = try {
            Socket(target.address, target.port)
        } catch (_: IOException) {
            client.close()
            return
        }
        connections += listOf(client, upstream)
        clients += client
        val both = listOf(client, upstream)
        Thread.ofVirtual().start { pump(client.inputStream, upstream.outputStream, closing = both) { sending } }
        Thread.ofVirtual().start { pump(upstream.inputStream, client.outputStream, closing = both) { answering } }
    }

    // Copies [input] to [output] as [pace] says, until either end closes, then closes both connections, so the other side sees the end too.
    private fun pump(input: InputStream, output: OutputStream, closing: List<Socket>, pace: () -> Pace) {

        try {
            val buffer = ByteArray(BUFFER_SIZE)
            var first = true
            while (true) {
                val read = input.read(buffer)
                if (read < 0) { break }
                output.forward(buffer, read, first, pace)
                first = false
            }
        } catch (_: IOException) {
            // One end closed: the relay ends this connection.
        } finally {
            closing.forEach(Socket::close)
        }
    }

    private fun OutputStream.forward(buffer: ByteArray, count: Int, first: Boolean, pace: () -> Pace) {

        while (pace() == Pace.Silent) {
            Thread.sleep(SILENCE_CHECK_INTERVAL.inWholeMilliseconds)
        }
        when (val current = pace()) {
            Pace.AtOnce, Pace.Silent -> write(buffer, 0, count)
            is Pace.FirstBytesAfter -> {
                if (first) { Thread.sleep(current.delay.inWholeMilliseconds) }
                write(buffer, 0, count)
            }
            is Pace.EachChunkAfter -> {
                Thread.sleep(current.delay.inWholeMilliseconds)
                write(buffer, 0, count)
            }
            is Pace.Trickling -> (0 until count).forEach { index ->
                Thread.sleep(current.interval.inWholeMilliseconds)
                write(buffer[index].toInt())
                flush()
            }
        }
        flush()
    }

    /** How bytes cross the relay in one direction. */
    sealed interface Pace {

        /** As they arrive. */
        data object AtOnce : Pace

        /** The first bytes of each connection after [delay], the rest as they arrive. */
        data class FirstBytesAfter(val delay: Duration) : Pace

        /** Each chunk of bytes as it arrives, after [delay], as a slow network adds latency to each message. */
        data class EachChunkAfter(val delay: Duration) : Pace

        /** One byte every [interval], so each read gets something soon while a whole message takes long. */
        data class Trickling(val interval: Duration) : Pace

        /** Held back, as a host that stopped answering would, until the pace changes. */
        data object Silent : Pace
    }

    companion object {
        // How much the relay reads at a time: a whole message of a small protocol exchange.
        private const val BUFFER_SIZE = 16 * 1024
        // How often a silent direction checks whether it may carry on.
        private val SILENCE_CHECK_INTERVAL = 10.milliseconds
    }
}
