package sollecitom.libs.swissknife.pulsar.test.utils

import eu.rekawek.toxiproxy.Proxy
import eu.rekawek.toxiproxy.ToxiproxyClient
import org.testcontainers.containers.Network
import org.testcontainers.toxiproxy.ToxiproxyContainer
import org.testcontainers.pulsar.PulsarContainer
import org.testcontainers.utility.DockerImageName

private const val TOXIPROXY_IMAGE = "ghcr.io/shopify/toxiproxy:2.9.0"
private const val BROKER_PORT = 6650
private const val PROXIED_BROKER_PORT = 8666

/**
 * A Toxiproxy in front of a Pulsar broker, on one Docker network, so a test can stall or cut the client's connection on its own schedule, which pausing or killing the broker
 * can't do precisely. The client reaches the broker through the proxy's address, as it would reach the broker's own.
 */
class ProxiedPulsar private constructor(val network: Network, val pulsar: PulsarContainer, val toxiproxy: ToxiproxyContainer) : AutoCloseable {

    /** The broker's binary protocol, through the proxy, listening from the start. */
    val proxy: Proxy = ToxiproxyClient(toxiproxy.host, toxiproxy.controlPort).createProxy("pulsar", "0.0.0.0:$PROXIED_BROKER_PORT", "${pulsar.networkAlias}:$BROKER_PORT")

    /** The broker URL a client uses to go through the proxy. */
    val brokerUrl: String get() = "pulsar://${toxiproxy.host}:${toxiproxy.getMappedPort(PROXIED_BROKER_PORT)}"

    override fun close() {
        pulsar.stop()
        toxiproxy.stop()
        network.close()
    }

    companion object {

        /** Starts the proxy, then the broker behind it, with [brokerSettings]. */
        fun start(brokerSettings: Map<String, String> = PulsarTestBrokerSettings.default): ProxiedPulsar {

            val network = Network.newNetwork()
            val toxiproxy = ToxiproxyContainer(DockerImageName.parse(TOXIPROXY_IMAGE)).withNetwork(network).apply { start() }
            val pulsar = newPulsarContainer(brokerSettings = brokerSettings).withNetworkAndAliases(network).apply { start() }
            return ProxiedPulsar(network, pulsar, toxiproxy)
        }
    }
}
