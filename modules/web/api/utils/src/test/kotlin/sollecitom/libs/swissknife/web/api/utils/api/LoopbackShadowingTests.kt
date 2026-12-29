package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.isSuccess
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardSocketOptions.SO_REUSEADDR
import java.nio.channels.ServerSocketChannel

// Pins the kernel rule behind binding random ports without address reuse, not a behaviour of the product: on macOS, a listener on every address that shares its address can take a port another listener holds on loopback, and callers at localhost keep reaching the loopback one.
@TestInstance(PER_CLASS)
class LoopbackShadowingTests {

    @BeforeAll
    fun onMacOsOnly() = assumeTrue(System.getProperty("os.name").startsWith("Mac"))

    @Test
    fun `binding every address with address reuse on a port another listener holds on loopback`() {

        ServerSocketChannel.open().use { loopbackListener ->
            loopbackListener.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))

            val attempt = catchingFailures { bindEveryAddress(port = loopbackListener.port, reusingTheAddress = true) }

            assertThat(attempt).isSuccess()
        }
    }

    @Test
    fun `binding every address without address reuse on a port another listener holds on loopback`() {

        ServerSocketChannel.open().use { loopbackListener ->
            loopbackListener.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))

            val attempt = catchingFailures { bindEveryAddress(port = loopbackListener.port, reusingTheAddress = false) }

            assertThat(attempt).failedThrowing<BindException>()
        }
    }

    private fun bindEveryAddress(port: Int, reusingTheAddress: Boolean) = ServerSocketChannel.open().use { listener ->
        listener.setOption(SO_REUSEADDR, reusingTheAddress)
        listener.bind(InetSocketAddress(port))
    }

    private val ServerSocketChannel.port get() = (localAddress as InetSocketAddress).port
}
