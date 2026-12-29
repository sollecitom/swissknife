package sollecitom.libs.swissknife.web.api.utils.filters

import sollecitom.libs.swissknife.kotlin.failure.policy.stackTraceText
import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.filter.ServerFilters
import org.http4k.server.Jetty
import org.http4k.server.asServer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.json.JSONObject
import sollecitom.libs.swissknife.web.api.domain.failure.http.ServerFailed
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.utils.APPLICATION_PROBLEM_JSON
import sollecitom.libs.swissknife.web.api.utils.receivedFailure
import org.http4k.core.ContentType
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@TestInstance(PER_CLASS)
class CatchAndLogErrorsRequestFilterTests {

    @Test
    fun `a failing request is logged by method and path only`() {

        val handler = ServerFilters.catchAndLogErrors.then { error("boom") }
        val request = Request(POST, "/things/42?email=someone@example.com")
            .header("Authorization", "Bearer secret-token")
            .header("Cookie", "session=secret-cookie")
            .body("""{"ssn":"secret-body"}""")

        val (response, logs) = withCapturedLogsOf(CatchAndLogErrorsRequestFilter) { handler(request) }

        val logged = logs.joinToString(separator = "\n", transform = LogEntry::loggedText)
        assertThat(response.status).isEqualTo(Status.INTERNAL_SERVER_ERROR)
        assertThat(logs).hasMessagesContaining("POST /things/42")
        assertThat(logged).doesNotContain("secret-token")
        assertThat(logged).doesNotContain("secret-cookie")
        assertThat(logged).doesNotContain("secret-body")
        assertThat(logged).doesNotContain("someone@example.com")
    }

    @Test
    fun `a handler failing with a plain error gets the server failure, which may have applied`() {

        val handler = ServerFilters.catchAndLogErrors.then { throw AssertionError("a broken invariant") }

        val (response, logs) = withCapturedLogsOf(CatchAndLogErrorsRequestFilter) { handler(Request(POST, "/things/42")) }

        assertThat(response.status).isEqualTo(Status.INTERNAL_SERVER_ERROR)
        assertThat(response.header("Content-Type")).isEqualTo(ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
        assertThat(response.receivedFailure(HttpFailure.httpReasonsJsonSerde).failure).isEqualTo(ServerFailed)
        assertThat(logs).hasMessagesContaining("POST /things/42")
    }

    @Test
    fun `a handler interrupted while serving a request over Jetty gets the server failure`() {

        val server = ServerFilters.catchAndLogErrors.then { throw InterruptedException("interrupted while handling") }.asServer(Jetty(0)).start()

        val response = server.use {
            HttpClient.newHttpClient().use { client -> client.send(HttpRequest.newBuilder(URI("http://localhost:${server.port()}/things/42")).build(), HttpResponse.BodyHandlers.ofString()) }
        }

        assertThat(response.statusCode()).isEqualTo(500)
        assertThat(HttpFailure.httpReasonsJsonSerde.deserialize(JSONObject(response.body()))).isEqualTo(ServerFailed)
    }
}

// What an entry puts in the output: its message and its error, including the error's causes and stack trace.
private val LogEntry.loggedText: String get() = listOfNotNull(message, error?.stackTraceText()).joinToString(separator = "\n")
