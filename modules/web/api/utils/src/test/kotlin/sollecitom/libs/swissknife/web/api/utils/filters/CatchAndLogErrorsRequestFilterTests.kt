package sollecitom.libs.swissknife.web.api.utils.filters

import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.filter.ServerFilters
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf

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
    fun `a handler failing with a plain error gets the fixed answer`() {

        val handler = ServerFilters.catchAndLogErrors.then { throw AssertionError("a broken invariant") }

        val (response, logs) = withCapturedLogsOf(CatchAndLogErrorsRequestFilter) { handler(Request(POST, "/things/42")) }

        assertThat(response.status).isEqualTo(Status.INTERNAL_SERVER_ERROR)
        assertThat(response.bodyString()).isEqualTo("Something went wrong on the server.")
        assertThat(logs).hasMessagesContaining("POST /things/42")
    }
}

// What an entry puts in the output: its message and its error, including the error's causes and stack trace.
private val LogEntry.loggedText: String get() = listOfNotNull(message, error?.stackTraceToString()).joinToString(separator = "\n")
