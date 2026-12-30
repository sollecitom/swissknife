package sollecitom.libs.swissknife.web.api.utils.api

import org.eclipse.jetty.http.HttpHeader
import org.eclipse.jetty.http.HttpStatus
import org.eclipse.jetty.server.Request
import org.eclipse.jetty.server.Response
import org.eclipse.jetty.server.handler.ErrorHandler
import org.eclipse.jetty.util.Callback
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.serverFailed
import sollecitom.libs.swissknife.web.api.json.serialization.httpReasonsJsonSerde
import sollecitom.libs.swissknife.web.api.utils.APPLICATION_PROBLEM_JSON
import org.http4k.core.ContentType
import java.nio.ByteBuffer

/**
 * What a client sees when Jetty answers an error itself, instead of Jetty's own page, which shows the failure's class and message, echoes the request's URI and names Jetty's version.
 * A 500, which Jetty answers when a failure gets past every filter (a fatal one, such as a [LinkageError], which the failure policy passes on), carries the fixed `http.server-failed` failure, as `CatchAndLogErrorsRequestFilter` answers.
 * Any other status Jetty answers itself (a malformed request, a URI or headers too long, a request arriving while the server stops) carries no body, since no reason declares those, and its status says it all.
 * Jetty has already logged the failure when it calls this; this only shapes the answer, and never sees or changes what happens to the failure.
 * Jetty catches every `Throwable` a handler throws and keeps serving, so [HttpApi] hands a fatal failure to the process's halter before Jetty sees it; Jetty calls this afterwards, and a failure in here is outside what the halter sees.
 */
internal object ProblemJsonErrorHandler : Request.Handler {

    // Built when the server is built, not on the first 500: a failure to build it (a class that can't link) then fails the server's start, instead of surfacing inside Jetty's error handling, where nothing would halt on it.
    private val serverFailedBody: ByteArray = HttpFailure.httpReasonsJsonSerde.serialize(HttpFailure.Failed.serverFailed).toString().encodeToByteArray()

    override fun handle(request: Request, response: Response, callback: Callback): Boolean {

        response.headers.put(ErrorHandler.ERROR_CACHE_CONTROL)
        when (response.status) {
            HttpStatus.INTERNAL_SERVER_ERROR_500 -> {
                response.headers.put(HttpHeader.CONTENT_TYPE, ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
                response.headers.put(HttpHeader.CONTENT_LENGTH, serverFailedBody.size.toLong())
                response.write(true, ByteBuffer.wrap(serverFailedBody).asReadOnlyBuffer(), callback)
            }
            else -> {
                response.headers.put(HttpHeader.CONTENT_LENGTH, 0L)
                response.write(true, null, callback)
            }
        }
        return true
    }
}
