package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.isFalse
import org.http4k.core.Response
import org.http4k.core.Status
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.StandardSocketOptions.SO_REUSEADDR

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
}
