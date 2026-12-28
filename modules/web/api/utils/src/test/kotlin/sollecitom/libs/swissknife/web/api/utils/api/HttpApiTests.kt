package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.http4k.core.Response
import org.http4k.core.Status
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.InetSocketAddress
import java.net.StandardSocketOptions.SO_REUSEADDR
import java.nio.channels.ServerSocketChannel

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

        val attempt = runCatching { api.listeningChannel }

        assertThat(attempt).failedThrowing<IllegalStateException>()
    }

    // A port nothing listens on now, so the server can take it as a specified port; without address reuse, as one held on loopback could otherwise be handed out.
    private fun freePort(): Int = ServerSocketChannel.open().use { probe ->
        probe.setOption(SO_REUSEADDR, false)
        probe.bind(InetSocketAddress(0))
        (probe.localAddress as InetSocketAddress).port
    }
}
