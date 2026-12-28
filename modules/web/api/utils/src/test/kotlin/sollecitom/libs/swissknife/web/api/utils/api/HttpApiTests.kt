package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.runBlocking
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.routing.bind
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.StandardSocketOptions.SO_REUSEADDR
import java.nio.channels.ServerSocketChannel
import java.util.concurrent.ConcurrentLinkedQueue

@TestInstance(PER_CLASS)
class HttpApiTests {

    @Test
    fun `listening on a random port`() = test {

        val api = HttpApi(app = { Response(Status.OK) }, requestedPort = RequestedPort.randomAvailable)

        api.start()
        val sharesItsAddress = try {
            api.listeningChannel.getOption(SO_REUSEADDR)
        } finally {
            api.stop()
        }

        assertThat(sharesItsAddress).isFalse()
    }

    @Test
    fun `listening on a specified port`() = test {

        val api = HttpApi(app = { Response(Status.OK) }, requestedPort = RequestedPort(freePort()))

        api.start()
        val sharesItsAddress = try {
            api.listeningChannel.getOption(SO_REUSEADDR)
        } finally {
            api.stop()
        }

        assertThat(sharesItsAddress).isTrue()
    }

    @Test
    fun `reading the listening channel of a server not started`() {

        val api = HttpApi(app = { Response(Status.OK) }, requestedPort = RequestedPort.randomAvailable)

        val attempt = runCatching { api.listeningChannel }

        assertThat(attempt).failedThrowing<IllegalStateException>()
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class RequestBodySizeLimit {

        private val maximumSize = 1024L
        private val receivedBodies = ConcurrentLinkedQueue<ByteArray>()
        private val api = HttpApi(endpoints = setOf(BodyRecordingEndpoint(receivedBodies)), requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = maximumSize)

        @BeforeAll
        fun startServer() = runBlocking { api.start() }

        @AfterAll
        fun stopServer() = runBlocking { api.stop() }

        @BeforeEach
        fun forgetReceivedBodies() = receivedBodies.clear()

        @Test
        fun `sending a body of the maximum size`() {

            val body = ByteArray(maximumSize.toInt()) { index -> ('a' + index % 26).code.toByte() }

            val status = send(headers = "Content-Length: ${body.size}", body = body)

            assertThat(status).isEqualTo(200)
            assertThat(receivedBodies.single()).isEqualTo(body)
        }

        @Test
        fun `declaring a body over the maximum size`() {

            val status = send(headers = "Content-Length: ${maximumSize + 1}", body = ByteArray(0))

            assertThat(status).isEqualTo(413)
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a chunked body over the maximum size`() {

            val chunk = ByteArray(maximumSize.toInt() + 1) { 'a'.code.toByte() }
            val chunkedBody = "${chunk.size.toString(16)}\r\n".encodeToByteArray() + chunk + "\r\n0\r\n\r\n".encodeToByteArray()

            val status = send(headers = "Transfer-Encoding: chunked", body = chunkedBody)

            assertThat(status).isEqualTo(413)
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a body shorter than its declared length`() {

            val status = send(headers = "Content-Length: 100", body = ByteArray(10) { 'a'.code.toByte() })

            assertThat(status).isEqualTo(400)
            assertThat(receivedBodies).isEmpty()
        }

        // Sends one POST over a plain socket, then closes the sending side, and reads the status code the server answers with.
        private fun send(headers: String, body: ByteArray): Int = Socket(InetAddress.getLoopbackAddress(), api.port.value).use { socket ->
            socket.soTimeout = 10_000
            val head = "POST ${BodyRecordingEndpoint.PATH} HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n$headers\r\n\r\n"
            socket.getOutputStream().apply { write(head.encodeToByteArray() + body) }.flush()
            socket.shutdownOutput()
            socket.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }
    }

    private class BodyRecordingEndpoint(private val receivedBodies: ConcurrentLinkedQueue<ByteArray>) : Endpoint {

        override val path = PATH
        override val methods = setOf(Method.POST)
        override val route = path bind Method.POST to { request: Request -> Response(Status.OK).also { receivedBodies += request.body.stream.readAllBytes() } }

        companion object {
            const val PATH = "/bodies"
        }
    }

    // A port nothing listens on now, so the server can take it as a specified port; without address reuse, as one held on loopback could otherwise be handed out.
    private fun freePort(): Int = ServerSocketChannel.open().use { probe ->
        probe.setOption(SO_REUSEADDR, false)
        probe.bind(InetSocketAddress(0))
        (probe.localAddress as InetSocketAddress).port
    }
}
