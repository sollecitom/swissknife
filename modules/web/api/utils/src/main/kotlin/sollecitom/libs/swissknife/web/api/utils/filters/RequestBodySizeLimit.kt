package sollecitom.libs.swissknife.web.api.utils.filters

import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import sollecitom.libs.swissknife.http4k.utils.contentType
import java.nio.ByteBuffer

/**
 * Answers 413 to a request whose body is over [maximumSize] bytes, without calling the handler: at once when its declared length is over, otherwise after reading at most one byte past the limit.
 * A body within the limit reaches the handler held in memory, as the JSON body lenses would read it anyway.
 * The limit bounds one request, not all of them together, and a slow sender holds its buffer until the server's idle timeout.
 */
internal class RequestBodySizeLimit(private val maximumSize: Long) : Filter {

    private val bytesToRead = Math.toIntExact(Math.addExact(maximumSize, 1))

    override fun invoke(next: HttpHandler): HttpHandler = { request ->

        when (val body = request.bodyWithinLimit()) {
            null -> overTheLimit()
            else -> next(request.body(body))
        }
    }

    private fun Request.bodyWithinLimit(): Body? {

        val declaredSize = header("Content-Length")?.toLongOrNull()
        if (declaredSize != null && declaredSize > maximumSize) { return null }
        val bytes = body.stream.use { stream -> stream.readNBytes(bytesToRead) }
        return if (bytes.size > maximumSize) null else Body(ByteBuffer.wrap(bytes))
    }

    private fun overTheLimit() = Response(Status.REQUEST_ENTITY_TOO_LARGE).contentType(ContentType.TEXT_PLAIN).body("the request body is over the limit of $maximumSize bytes")
}
