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
import sollecitom.libs.swissknife.web.api.json.serialization.jsonSerde

@TestInstance(PER_CLASS)
class HttpFailureResponsesTests {

    @Test
    fun `a failure is answered with its status, as problem JSON, with the body the serializer writes`() {

        val failure = RequestBodyTooLarge(maximumSizeInBytes = 1024)

        val response = Response.failure(failure, HttpFailure.jsonSerde)

        assertThat(response.status).isEqualTo(Status.REQUEST_ENTITY_TOO_LARGE)
        assertThat(response.header("Content-Type")).isEqualTo("application/problem+json")
        assertThat(JSONObject(response.bodyString()).toMap()).isEqualTo(JSONObject(HttpFailure.jsonSerde.serialize(failure).toString()).toMap())
    }

    @Test
    fun `a failure is read beside the status the response arrived with, even when its status member disagrees`() {

        val failure = RequestBodyTooLarge(maximumSizeInBytes = 1024)
        val relayed = Response.failure(failure, HttpFailure.jsonSerde).status(Status.BAD_GATEWAY)

        val received = relayed.receivedFailure(HttpFailure.jsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = failure, status = Status.BAD_GATEWAY))
    }

    @Test
    fun `a body that isn't a JSON object reads as a failure without a code, which may have applied`() {

        val page = Response(Status.BAD_GATEWAY).contentType(ContentType.TEXT_HTML).body("<html><body>Bad Gateway</body></html>")

        val received = page.receivedFailure(HttpFailure.jsonSerde)

        assertThat(received).isEqualTo(ReceivedHttpFailure(failure = HttpFailure.Unrecognised(type = "about:blank", effect = Effect.MayHaveApplied, reason = null, status = null, fields = emptyMap()), status = Status.BAD_GATEWAY))
    }
}
