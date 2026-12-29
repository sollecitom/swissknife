package sollecitom.libs.swissknife.pulsar.test.utils

import org.apache.pulsar.client.admin.PulsarAdmin
import org.apache.pulsar.client.admin.PulsarAdminBuilder
import org.apache.pulsar.client.api.ClientBuilder
import org.apache.pulsar.client.api.PulsarClient
import org.testcontainers.containers.Network
import org.testcontainers.containers.wait.strategy.WaitStrategy
import org.testcontainers.pulsar.PulsarContainer
import org.testcontainers.utility.DockerImageName
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

private const val PULSAR_DOCKER_IMAGE_NAME = "apachepulsar/pulsar"
private const val DEFAULT_PULSAR_DOCKER_IMAGE_VERSION = "5.0.2"
// The default version's image, so a tag pushed again can't change what tests run.
private const val DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST = "sha256:76f97de0c6a2935f7744a9eadad4e78d17d30c8e57c6bd51712a388a70140c40"
private const val PULSAR_NETWORK_ALIAS = "pulsar"

private fun pulsarDockerImageName(version: String) = when (version) {
    DEFAULT_PULSAR_DOCKER_IMAGE_VERSION -> DockerImageName.parse("$PULSAR_DOCKER_IMAGE_NAME@$DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST")
    else -> DockerImageName.parse("$PULSAR_DOCKER_IMAGE_NAME:$version")
}

fun newPulsarContainer(version: String = DEFAULT_PULSAR_DOCKER_IMAGE_VERSION, startupAttempts: Int = 10, startupTimeout: Duration = 2.minutes, waitStrategy: WaitStrategy = PulsarWaitStrategies.availableAdminClusterHttpEndpoint): PulsarContainer {

    return pulsarDockerImageName(version).let(::PulsarContainer)
        .withStartupAttempts(startupAttempts)
        .withStartupTimeout(startupTimeout.toJavaDuration())
        .withEnv("PULSAR_PREFIX_advertisedAddress", "localhost")
        .apply { setWaitStrategy(waitStrategy) }
}

fun PulsarContainer.withBrokerEnv(propertyName: String, propertyValue: String) = withEnv("PULSAR_PREFIX_$propertyName", propertyValue)

fun PulsarContainer.withBrokerEnv(variables: Map<String, String>): PulsarContainer {

    return variables.entries.map(Map.Entry<String, String>::toPair).fold(this) { container, (propertyName, propertyValue) -> container.withBrokerEnv(propertyName, propertyValue) }
}

fun PulsarContainer.withNetworkAndAliases(network: Network, vararg aliases: String = arrayOf(PULSAR_NETWORK_ALIAS)): PulsarContainer = withNetwork(network).withNetworkAliases(*aliases)

fun PulsarContainer.client(customise: ClientBuilder.() -> Unit = {}): PulsarClient = PulsarClient.builder().serviceUrl(pulsarBrokerUrl).also(customise).build()

fun PulsarContainer.admin(customise: PulsarAdminBuilder.() -> Unit = {}): PulsarAdmin = PulsarAdmin.builder().serviceHttpUrl(httpServiceUrl).also(customise).build()

val PulsarContainer.networkAlias: String get() = PULSAR_NETWORK_ALIAS

val PulsarContainer.brokerURI: URI get() = URI.create(pulsarBrokerUrl)
val PulsarContainer.httpServiceURI: URI get() = URI.create(httpServiceUrl)