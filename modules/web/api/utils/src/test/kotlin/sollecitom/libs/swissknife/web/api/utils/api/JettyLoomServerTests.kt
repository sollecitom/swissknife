package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.eclipse.jetty.server.Server
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort

// Which port the kernel hands out can't be steered, and listeners this JVM or another one opens on loopback are never handed out, unlike some native apps' (one held port 55729 and answered a service's requests with 500s).
// So these check the connector's address sharing directly, the narrowest check that a random port can't land on such a listener.
@TestInstance(PER_CLASS)
class JettyLoomServerTests {

    @Test
    fun `listening on a random port`() {

        val connector = httpConnector(RequestedPort.randomAvailable)(Server())

        assertThat(connector.reuseAddress).isFalse()
    }

    @Test
    fun `listening on a specified port`() {

        val connector = httpConnector(RequestedPort(SPECIFIED_PORT))(Server())

        assertThat(connector.reuseAddress).isTrue()
    }

    private companion object {
        const val SPECIFIED_PORT = 50000
    }
}
