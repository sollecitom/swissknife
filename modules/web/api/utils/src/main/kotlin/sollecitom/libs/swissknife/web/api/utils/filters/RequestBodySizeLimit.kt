package sollecitom.libs.swissknife.web.api.utils.filters

import org.http4k.core.Body
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyTimedOut
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyTooLarge
import sollecitom.libs.swissknife.web.api.domain.failure.http.requestBodyUnreadable
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde
import sollecitom.libs.swissknife.web.api.utils.api.requireAcceptedRequestBodySize
import sollecitom.libs.swissknife.web.api.utils.failure
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException

/**
 * Answers 413 to a request whose body is over [maximumSize] bytes, without calling the handler: at once when its declared length is over, otherwise after reading at most one byte past the limit.
 * A body that can't be read whole is answered 400, or 408 when the sender stopped sending, each as its typed failure (`http.request-body-too-large`, `http.request-body-unreadable`, `http.request-body-timed-out`) like every other refusal.
 * A body within the limit reaches the handler held in memory, as the JSON body lenses would read it anyway.
 * The limit bounds one request, not all of them together, and a slow sender holds its buffer until the server's idle timeout.
 */
internal class RequestBodySizeLimit(private val maximumSize: Long) : Filter {

    init {
        requireAcceptedRequestBodySize(maximumSize)
    }

    private val bytesToRead = Math.toIntExact(Math.addExact(maximumSize, 1))

    override fun invoke(next: HttpHandler): HttpHandler = { request ->

        when (val reading = request.readBody()) {
            is BodyReading.WithinLimit -> next(request.body(reading.body))
            BodyReading.OverLimit -> Response.failure(HttpFailure.Refused.requestBodyTooLarge(maximumSizeInBytes = maximumSize, measured = RequestBodyTooLarge.Measured.AsSent), HttpFailure.httpReasonsJsonSerde)
            BodyReading.Unreadable -> Response.failure(HttpFailure.Refused.requestBodyUnreadable, HttpFailure.httpReasonsJsonSerde)
            BodyReading.TimedOut -> Response.failure(HttpFailure.Refused.requestBodyTimedOut, HttpFailure.httpReasonsJsonSerde)
        }
    }

    private fun Request.readBody(): BodyReading {

        val declaredSize = header("Content-Length")?.toLongOrNull()
        if (declaredSize != null && declaredSize > maximumSize) { return BodyReading.OverLimit }
        val bytes = try {
            body.stream.use { stream -> stream.readNBytes(bytesToRead) }
        } catch (failure: IOException) {
            return if (failure.isTimeout()) BodyReading.TimedOut else BodyReading.Unreadable
        }
        return if (bytes.size > maximumSize) BodyReading.OverLimit else BodyReading.WithinLimit(Body(ByteBuffer.wrap(bytes)))
    }

    private fun IOException.isTimeout() = (sequenceOf(this) + causes).any { it is TimeoutException || it is SocketTimeoutException }

    private sealed interface BodyReading {

        class WithinLimit(val body: Body) : BodyReading
        data object OverLimit : BodyReading
        data object Unreadable : BodyReading
        data object TimedOut : BodyReading
    }
}
