package sollecitom.libs.swissknife.http4k.server.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import kotlinx.coroutines.delay
import org.http4k.client.ApacheClient
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.eclipse.jetty.util.thread.QueuedThreadPool
import org.http4k.server.Jetty
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor

@TestInstance(PER_CLASS)
class ExampleTests {

    @Test
    fun `sending a request to a server and getting a response`() {

        var isServerThreadVirtual = false

        suspend fun testApp(request: Request): Response {

            isServerThreadVirtual = Thread.currentThread().isVirtual
            delay(1) // simulating some async operation without cpu load
            return Response(OK).body("Hello, ${request.query("name")}!")
        }

        ::testApp.asServer(jettyLoomOnARandomPort()).start().use { server ->
            val client = ApacheClient()
            val request = Request(Method.GET, "http://localhost:${server.port()}").query("name", "John Doe")

            val response = client(request)
            assertThat(response.status).isEqualTo(OK)
            assertThat(isServerThreadVirtual).isTrue()
        }
    }

    // Like http4k's JettyLoom(0), but without address reuse, so on macOS the port can't be one another process holds on loopback, which would answer the request instead.
    private fun jettyLoomOnARandomPort() = Jetty(0, Server(QueuedThreadPool().apply { virtualThreadsExecutor = newVirtualThreadPerTaskExecutor() }).apply {
        addConnector(ServerConnector(this).apply { reuseAddress = false })
    })
}