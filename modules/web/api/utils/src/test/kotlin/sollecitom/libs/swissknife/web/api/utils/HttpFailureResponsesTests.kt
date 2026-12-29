package sollecitom.libs.swissknife.web.api.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.http4k.core.ContentType
import org.http4k.core.Response
import org.http4k.core.Status
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.http4k.utils.contentType
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde

@TestInstance(PER_CLASS)
class HttpFailureResponsesTests {

    private val failure = RequestBodyTooLarge(maximumSizeInBytes = 1024, measured = RequestBodyTooLarge.Measured.AsSent)
    private val withoutACode = HttpFailure.Unrecognised(type = "about:blank", effect = Effect.MayHaveApplied, reason = null, status = null, fields = emptyMap())

    @Test
    fun `a failure is answered with its status, as problem JSON, with the body the serializer writes`() {

        val response = Response.failure(failure, HttpFailure.httpReasonsJsonSerde)

        assertThat(response.status).isEqualTo(Status.REQUEST_ENTITY_TOO_LARGE)
        assertThat(response.header("Content-Type")).isEqualTo("application/problem+json")
        assertThat(JSONObject(response.bodyString()).toMap()).isEqualTo(JSONObject(HttpFailure.httpReasonsJsonSerde.serialize(failure).toString()).toMap())
    }

    @Test
    fun `a failure is read beside the status the response arrived with, even when its status member disagrees`() {

        val relayed = Response.failure(failure, HttpFailure.httpReasonsJsonSerde).status(Status.BAD_GATEWAY)

        val received = relayed.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = failure, status = Status.BAD_GATEWAY))
    }

    @Test
    fun `a problem JSON content type with parameters, in any case, is read`() {

        val response = Response.failure(failure, HttpFailure.httpReasonsJsonSerde).header("Content-Type", "Application/Problem+JSON; charset=utf-8")

        val received = response.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received.failure).isEqualTo(failure)
    }

    @Test
    fun `a body that isn't a JSON object reads as a failure without a code, which may have applied`() {

        val page = Response(Status.BAD_GATEWAY).contentType(ContentType.APPLICATION_PROBLEM_JSON).body("<html><body>Bad Gateway</body></html>")

        val received = page.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = withoutACode, status = Status.BAD_GATEWAY))
    }

    @Test
    fun `a failure body that isn't problem JSON is read for no code or effect`() {

        val asPlainJson = Response.failure(failure, HttpFailure.httpReasonsJsonSerde).contentType(ContentType.APPLICATION_JSON)

        val received = asPlainJson.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = withoutACode, status = Status.REQUEST_ENTITY_TOO_LARGE))
    }

    @Test
    fun `a failure body longer than the largest one read is read for no code or effect`() {

        val padded = HttpFailure.httpReasonsJsonSerde.serialize(failure).toString().let { json -> " ".repeat(MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES) + json }
        val response = Response(Status.REQUEST_ENTITY_TOO_LARGE).contentType(ContentType.APPLICATION_PROBLEM_JSON).body(padded)

        val received = response.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = withoutACode, status = Status.REQUEST_ENTITY_TOO_LARGE))
    }

    @Test
    fun `a failure body of exactly the largest size read is read`() {

        val json = HttpFailure.httpReasonsJsonSerde.serialize(failure).toString()
        val padded = " ".repeat(MAXIMUM_RECEIVED_FAILURE_BODY_SIZE_IN_BYTES - json.length) + json
        val response = Response(Status.REQUEST_ENTITY_TOO_LARGE).contentType(ContentType.APPLICATION_PROBLEM_JSON).body(padded)

        val received = response.receivedFailure(HttpFailure.httpReasonsJsonSerde)

        assertThat(received.failure).isEqualTo(failure)
    }
}
