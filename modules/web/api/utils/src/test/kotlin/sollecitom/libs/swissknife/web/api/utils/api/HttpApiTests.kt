package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.runBlocking
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.then
import org.http4k.filter.ServerFilters
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.http4k.utils.bytes
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments
import sollecitom.libs.swissknife.web.api.utils.filters.catchAndLogErrors
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTimedOut
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyUnreadable
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde
import sollecitom.libs.swissknife.web.api.utils.APPLICATION_PROBLEM_JSON
import sollecitom.libs.swissknife.web.api.utils.receivedFailure
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeoutException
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

        val attempt = catchingFailures { api.listeningChannel }

        assertThat(attempt).failedThrowing<IllegalStateException>()
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class RequestBodySizeLimit {

        private val maximumSize = 1024L
        private val receivedBodies = ConcurrentLinkedQueue<ByteArray>()
        private val bodiesSeenByFilter = ConcurrentLinkedQueue<ByteArray>()
        private val statusesSeenByResponseFilter = ConcurrentLinkedQueue<Status>()
        private val api = HttpApi(endpoints = setOf(BodyRecordingEndpoint(receivedBodies)), requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = maximumSize, requestFilter = ServerFilters.catchAndLogErrors.then(BodyRecordingFilter(bodiesSeenByFilter)), responseFilter = StatusRecordingFilter(statusesSeenByResponseFilter))

        @BeforeAll
        fun startServer() = runBlocking { api.start() }

        @AfterAll
        fun stopServer() = runBlocking { api.stop() }

        @BeforeEach
        fun forgetReceivedBodies() {

            receivedBodies.clear()
            bodiesSeenByFilter.clear()
            statusesSeenByResponseFilter.clear()
        }

        @Test
        fun `sending a body of the maximum size`() {

            val body = ByteArray(maximumSize.toInt()) { index -> ('a' + index % 26).code.toByte() }

            val response = send(headers = "Content-Length: ${body.size}", body = body)

            assertThat(response.status).isEqualTo(200)
            assertThat(bodiesSeenByFilter.single()).isEqualTo(body)
            assertThat(receivedBodies.single()).isEqualTo(body)
        }

        @Test
        fun `declaring a body over the maximum size`() {

            val response = send(headers = "Content-Length: ${maximumSize + 1}", body = ByteArray(0))

            assertThat(response.status).isEqualTo(413)
            assertThat(response.contentType).isEqualTo(ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
            assertThat(statusesSeenByResponseFilter.toList()).containsExactly(Status.REQUEST_ENTITY_TOO_LARGE)
            assertThat(bodiesSeenByFilter).isEmpty()
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a chunked body over the maximum size`() {

            val chunk = ByteArray(maximumSize.toInt() + 1) { 'a'.code.toByte() }
            val chunkedBody = "${chunk.size.toString(16)}\r\n".encodeToByteArray() + chunk + "\r\n0\r\n\r\n".encodeToByteArray()

            val response = send(headers = "Transfer-Encoding: chunked", body = chunkedBody)

            assertThat(response.status).isEqualTo(413)
            assertThat(bodiesSeenByFilter).isEmpty()
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a body shorter than its declared length`() {

            val response = send(headers = "Content-Length: 100", body = ByteArray(10) { 'a'.code.toByte() })

            assertThat(response.status).isEqualTo(400)
            assertThat(response.contentType).isEqualTo(ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a body that fails while it's read`() {

            val request = Request(Method.POST, BodyRecordingEndpoint.PATH).body(Body(FailingInputStream(IOException("connection reset"))))

            val response = api(request)

            assertThat(response.status).isEqualTo(Status.BAD_REQUEST)
            assertThat(statusesSeenByResponseFilter.toList()).containsExactly(Status.BAD_REQUEST)
            assertThat(response.header("Content-Type")).isEqualTo(ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
            assertThat(response.receivedFailure(HttpFailure.httpReasonsJsonSerde).failure).isEqualTo(RequestBodyUnreadable)
            assertThat(receivedBodies).isEmpty()
        }

        @Test
        fun `sending a body that stops arriving`() {

            val request = Request(Method.POST, BodyRecordingEndpoint.PATH).body(Body(FailingInputStream(IOException("idle", TimeoutException("idle timeout expired")))))

            val response = api(request)

            assertThat(response.status).isEqualTo(Status.REQUEST_TIMEOUT)
            assertThat(response.receivedFailure(HttpFailure.httpReasonsJsonSerde).failure).isEqualTo(RequestBodyTimedOut)
            assertThat(receivedBodies).isEmpty()
        }

        // Sends one POST over a plain socket, then closes the sending side, and reads the status code and content type the server answers with.
        private fun send(headers: String, body: ByteArray): RawResponse = Socket(InetAddress.getLoopbackAddress(), api.port.value).use { socket ->
            socket.soTimeout = 10_000
            val head = "POST ${BodyRecordingEndpoint.PATH} HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n$headers\r\n\r\n"
            socket.getOutputStream().apply { write(head.encodeToByteArray() + body) }.flush()
            socket.shutdownOutput()
            socket.getInputStream().bufferedReader().readRawResponse()
        }

        private fun BufferedReader.readRawResponse(): RawResponse {

            val status = readLine().split(' ')[1].toInt()
            val headers = generateSequence { readLine() }.takeWhile(String::isNotEmpty).toList()
            val contentType = headers.firstOrNull { it.startsWith("Content-Type:", ignoreCase = true) }?.substringAfter(':')?.trim()
            return RawResponse(status, contentType)
        }
    }

    @ParameterizedTest
    @MethodSource("unacceptedRequestBodySizes")
    fun `attempting to create a server with a request body size limit it doesn't accept`(size: TestArgument<Long>) {

        val attempt = catchingFailures { HttpApi(endpoints = emptySet(), requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = size.value) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @ParameterizedTest
    @MethodSource("unacceptedRequestBodySizes")
    fun `attempting to create an adapter configuration with a request body size limit it doesn't accept`(size: TestArgument<Long>) {

        val attempt = catchingFailures { HttpDrivingAdapter.Configuration(requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = size.value) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    private fun unacceptedRequestBodySizes() = parameterizedTestArguments(
        "zero" to 0L,
        "negative" to -1L,
        "Int.MAX_VALUE" to Int.MAX_VALUE.toLong(),
        "one past the largest accepted" to acceptedRequestBodySizes.endInclusive + 1,
    )

    private class RawResponse(val status: Int, val contentType: String?)

    private class FailingInputStream(private val failure: IOException) : InputStream() {

        override fun read(): Int = throw failure
    }

    private class StatusRecordingFilter(private val seenStatuses: ConcurrentLinkedQueue<Status>) : Filter {

        override fun invoke(next: HttpHandler): HttpHandler = { request ->
            next(request).also { response -> seenStatuses += response.status }
        }
    }

    private class BodyRecordingFilter(private val seenBodies: ConcurrentLinkedQueue<ByteArray>) : Filter {

        override fun invoke(next: HttpHandler): HttpHandler = { request ->
            seenBodies += request.body.bytes()
            next(request)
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
