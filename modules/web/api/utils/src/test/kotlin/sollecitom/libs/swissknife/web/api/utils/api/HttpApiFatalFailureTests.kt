package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.prop
import assertk.assertions.single
import kotlinx.coroutines.runBlocking
import org.http4k.core.Body
import org.http4k.core.Filter
import org.http4k.core.Method
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.filter.ServerFilters
import org.http4k.routing.bind
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.lifecycle.HaltingState
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.core.test.utils.lifecycle.RecordingProcessHalter
import sollecitom.libs.swissknife.http4k.utils.lens.jsonObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.asSchema
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint
import sollecitom.libs.swissknife.web.api.utils.filters.catchAndLogErrors
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// A fatal failure while serving a request goes to the halter, which these tests replace with recorders, so none of them can exit the test JVM.
@TestInstance(PER_CLASS)
class HttpApiFatalFailureTests {

    @Test
    suspend fun `a fatal failure in an endpoint halts, naming the request's method and path but not its query`() {

        val halter = RecordingProcessHalter()

        val response = serving(halter, endpoints = setOf(FailingEndpoint("/fatal") { throw NoClassDefFoundError("missing") })) { exchange("GET /fatal?token=secret HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }

        assertThat(response.status).isEqualTo(500)
        assertThat(halter.halts).single().given { halt ->
            assertThat(halt.reason).isInstanceOf<NoClassDefFoundError>()
            assertThat(halt.circumstances).isEqualTo("serving GET /fatal")
        }
    }

    @Test
    suspend fun `an exception in an endpoint doesn't halt`() {

        val halter = RecordingProcessHalter()

        val response = serving(halter, endpoints = setOf(FailingEndpoint("/broken") { throw IllegalStateException("broken") })) { exchange("GET /broken HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }

        assertThat(response.status).isEqualTo(500)
        assertThat(halter.halts).isEmpty()
    }

    @Test
    suspend fun `a fatal failure while a response's body is copied halts`() {

        val halter = RecordingProcessHalter()
        val endpoint = AnsweringEndpoint("/streaming") { Response(Status.OK).body(Body(FailingAfterSomeBytes(StackOverflowError("too deep")))) }

        serving(halter, endpoints = setOf(endpoint)) { exchange("GET /streaming HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }
        val halts = halter.awaitHalts(count = 1, timeout = 10.seconds)

        assertThat(halts).single().prop(RecordingProcessHalter.Halt::reason).isInstanceOf<StackOverflowError>()
    }

    @Test
    suspend fun `a fatal failure in a filter before routing halts`() {

        val halter = RecordingProcessHalter()
        val failingFilter = Filter { _ -> { _ -> throw NoClassDefFoundError("missing") } }

        serving(halter, endpoints = setOf(AnsweringEndpoint("/ok") { Response(Status.OK) }), requestFilter = failingFilter) { exchange("GET /ok HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }

        assertThat(halter.halts).single().prop(RecordingProcessHalter.Halt::reason).isInstanceOf<NoClassDefFoundError>()
    }

    @Test
    suspend fun `halting doesn't hold the request's thread`() {

        val shutdownInProgress = CountDownLatch(1)
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { shutdownInProgress.await() }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        val response = try {
            serving(halter, endpoints = setOf(FailingEndpoint("/fatal") { throw NoClassDefFoundError("missing") })) { exchange("GET /fatal HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }
        } finally {
            shutdownInProgress.countDown()
        }

        assertThat(response.status).isEqualTo(500)
    }

    @Test
    suspend fun `two fatal failures at once give one halt`() {

        val exits = AtomicInteger(0)
        val exited = CompletableFuture<Int>()
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { exits.incrementAndGet(); exited.complete(it) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)
        val bothInFlight = CyclicBarrier(2)
        val endpoint = FailingEndpoint("/fatal") { bothInFlight.await(10, SECONDS); throw NoClassDefFoundError("missing") }

        val logged = withCapturedLogsOf(ProcessHalter) {
            serving(halter, endpoints = setOf(endpoint)) {
                val requests = (1..2).map { CompletableFuture.supplyAsync { exchange("GET /fatal HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n").status } }
                requests.map { it.get(10, SECONDS) }
            }
        }
        exited.get(5, SECONDS)

        assertThat(logged.result).containsExactly(500, 500)
        assertThat(exits.get()).isEqualTo(1)
        // Only the halt's line is certain: whether the other failure, of the same class, is logged in full or counted depends on which request records its failure first.
        assertThat(logged.entries.map(LogEntry::message).filter { it.startsWith("Halting the process") }.map { it.substringBefore(":") }).containsExactly("Halting the process after a fatal failure while serving GET /fatal")
    }

    @Test
    suspend fun `a request in flight completes while the server stops`() {

        val halter = RecordingProcessHalter()
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val endpoint = AnsweringEndpoint("/slow") { entered.countDown(); proceed.await(10, SECONDS); Response(Status.OK) }
        val api = HttpApi(endpoints = setOf(endpoint), requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = 1024, halter = halter, requestFilter = ServerFilters.catchAndLogErrors)
        api.start()

        val response = CompletableFuture.supplyAsync { api.exchange("GET /slow HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }
        entered.await(10, SECONDS)
        val stopping = thread(name = "stopping") { runBlocking { api.stop() } }
        awaitUntil(timeoutMillis = 10_000) { api.isStopping }
        proceed.countDown()
        val status = response.get(10, SECONDS).status
        stopping.join(10_000)

        assertThat(status).isEqualTo(200)
        assertThat(stopping.isAlive).isFalse()
        halter.assertNoHalts()
    }

    @Test
    suspend fun `bodies nested up to and past what schema validation and JSON parsing allow are read on a request thread`() {

        val halter = RecordingProcessHalter()
        val depths = listOf(JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH, JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1, JsonParsing.MAX_NESTING_DEPTH, JsonParsing.MAX_NESTING_DEPTH + 1)

        val statuses = serving(halter, endpoints = setOf(NestedJsonEndpoint)) { depths.map { depth -> postJson(NestedJsonEndpoint.PATH, nestedObject(depth)).status } }

        halter.assertNoHalts()
        assertThat(statuses).containsExactly(200, 400, 400, 400)
    }

    @Test
    suspend fun `a request with the longest path a request's headers allow is routed`() {

        val halter = RecordingProcessHalter()
        val path = "/things/" + "a/".repeat(3_900)

        val response = serving(halter, endpoints = setOf(AnsweringEndpoint("/things/{id}") { Response(Status.OK) })) { exchange("GET $path HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") }

        assertThat(response.status).isEqualTo(404)
        halter.assertNoHalts()
    }

    @Test
    fun `the halting handler is the server's outermost`() {

        val api = HttpApi(app = { Response(Status.OK) }, requestedPort = RequestedPort.randomAvailable, halter = RecordingProcessHalter())

        assertThat(api.jettyHandler).isNotNull().isInstanceOf<FatalFailureHaltingHandler>()
    }

    // Waits for a condition the code under test exposes, checking it often, so the test moves on as soon as it holds.
    private fun awaitUntil(timeoutMillis: Long, condition: () -> Boolean) {

        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "the condition didn't hold within ${timeoutMillis}ms" }
            Thread.onSpinWait()
        }
    }

    private suspend fun <RESULT> serving(halter: ProcessHalter, endpoints: Set<Endpoint>, requestFilter: Filter = Filter.NoOp, exchanges: HttpApi.() -> RESULT): RESULT {

        val api = HttpApi(endpoints = endpoints, requestedPort = RequestedPort.randomAvailable, maximumRequestBodySize = 1024 * 1024, halter = halter, requestFilter = ServerFilters.catchAndLogErrors.then(requestFilter))
        api.start()
        return try {
            api.exchanges()
        } finally {
            api.stop()
        }
    }

    // Sends the request over a plain socket, so it goes through Jetty on a request thread of its own, and reads all of the answer.
    private fun HttpApi.exchange(request: String): RawExchange = Socket(InetAddress.getLoopbackAddress(), port.value).use { socket ->
        socket.soTimeout = 10_000
        socket.getOutputStream().apply { write(request.encodeToByteArray()) }.flush()
        RawExchange(socket.getInputStream().readAllBytes().decodeToString())
    }

    private fun HttpApi.postJson(path: String, json: String): RawExchange = exchange("POST $path HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nContent-Length: ${json.encodeToByteArray().size}\r\nConnection: close\r\n\r\n$json")

    private fun nestedObject(depth: Int): String = "{\"a\":".repeat(depth - 1) + "{}" + "}".repeat(depth - 1)

    private class RawExchange(text: String) {

        val status: Int = text.substringBefore("\r\n").split(' ')[1].toInt()
    }

    private class FailingEndpoint(override val path: String, private val failure: () -> Nothing) : Endpoint {

        override val methods = setOf(Method.GET)
        override val route = path bind Method.GET to { _: Request -> failure() }
    }

    private class AnsweringEndpoint(override val path: String, private val answer: () -> Response) : Endpoint {

        override val methods = setOf(Method.GET)
        override val route = path bind Method.GET to { _: Request -> answer() }
    }

    // Reads a JSON object as an endpoint does, then validates it against a schema that applies to every nested value.
    private object NestedJsonEndpoint : Endpoint {

        const val PATH = "/nested"
        private val lens = Body.jsonObject().toLens()
        private val schema = JSONObject().put("type", "object").put("additionalProperties", JSONObject().put("\$ref", "#")).asSchema()

        override val path = PATH
        override val methods = setOf(Method.POST)
        override val route = path bind Method.POST to { request: Request -> read(request) }

        private fun read(request: Request): Response = catchingFailures { schema.validate(lens(request)) }.fold(
            onSuccess = { failure -> if (failure == null) Response(Status.OK) else Response(Status.BAD_REQUEST) },
            onFailure = { Response(Status.BAD_REQUEST) }
        )
    }

    // A body that gives a few bytes, then fails, so the failure comes while the response is being copied.
    private class FailingAfterSomeBytes(private val failure: Throwable) : InputStream() {

        private var given = 0

        override fun read(): Int = if (given++ < 16) 'a'.code else throw failure
    }
}
