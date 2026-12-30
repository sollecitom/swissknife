package sollecitom.libs.swissknife.pulsar.test.utils

import org.apache.pulsar.client.admin.PulsarAdmin
import org.apache.pulsar.client.admin.PulsarAdminBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.PulsarClientBuilder
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.utils.newClient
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

/**
 * A Pulsar broker for tests, with [brokerSettings] applied: by default [PulsarTestBrokerSettings.default], which every test of the Pulsar adapter assumes.
 */
fun newPulsarContainer(version: String = DEFAULT_PULSAR_DOCKER_IMAGE_VERSION, startupAttempts: Int = 10, startupTimeout: Duration = 2.minutes, waitStrategy: WaitStrategy = PulsarWaitStrategies.availableAdminClusterHttpEndpoint, brokerSettings: Map<String, String> = PulsarTestBrokerSettings.default): PulsarContainer {

    return pulsarDockerImageName(version).let(::PulsarContainer)
        .withStartupAttempts(startupAttempts)
        .withStartupTimeout(startupTimeout.toJavaDuration())
        .withEnv("PULSAR_PREFIX_advertisedAddress", "localhost")
        .withBrokerEnv(brokerSettings)
        .apply { setWaitStrategy(waitStrategy) }
}

/** The broker settings the Pulsar adapter's tests run with. */
object PulsarTestBrokerSettings {

    /** The message size limit the tests' clients use, L: the broker's limit below leaves room for it to travel as one entry. */
    const val MESSAGE_SIZE_LIMIT = "16MiB"

    /** One entry bucket per segment, and no more ever, so each segment has one consumer and keeps its order; the operator requirement the adapter's README states. */
    val perSegmentOrder: Map<String, String> = mapOf("scalableTopicEntryBucketBudget" to "1", "scalableTopicEntryBucketMaxPerSegment" to "1")

    /** The broker stamps each entry with its index and its own time (PIP-70), and sends both to clients. */
    val brokerEntryMetadata: Map<String, String> = mapOf(
        "brokerEntryMetadataInterceptors" to "org.apache.pulsar.common.intercept.AppendIndexMetadataInterceptor,org.apache.pulsar.common.intercept.AppendBrokerTimestampMetadataInterceptor",
        "exposingBrokerEntryMetadataToClientEnabled" to "true",
    )

    /**
     * What else the tests rely on: a short grace period for a crashed consumer's segments, no autoscaling so segment counts stay what each test created, and a broker limit
     * (17 MiB, with the frame size to match) above the tests' message size limit of 16 MiB.
     */
    val forTests: Map<String, String> = mapOf(
        "scalableTopicConsumerSessionGracePeriodSeconds" to "5",
        "scalableTopicAutoScaleEnabled" to "false",
        "maxMessageSize" to "17825792",
        "nettyMaxFrameSizeBytes" to "17836032",
    )

    /** Every setting the adapter's tests assume. */
    val default: Map<String, String> = perSegmentOrder + brokerEntryMetadata + forTests

    /** The same, with the broker stamping no entries, to show a log entry comes from the broker. */
    val withoutBrokerEntryMetadata: Map<String, String> = perSegmentOrder + forTests

    /** The same, with Pulsar's default entry bucket budget, for the per-key order a broker falls back to. */
    val withDefaultBucketBudget: Map<String, String> = brokerEntryMetadata + forTests
}

fun PulsarContainer.withBrokerEnv(propertyName: String, propertyValue: String) = withEnv("PULSAR_PREFIX_$propertyName", propertyValue)

fun PulsarContainer.withBrokerEnv(variables: Map<String, String>): PulsarContainer {

    return variables.entries.map(Map.Entry<String, String>::toPair).fold(this) { container, (propertyName, propertyValue) -> container.withBrokerEnv(propertyName, propertyValue) }
}

fun PulsarContainer.withNetworkAndAliases(network: Network, vararg aliases: String = arrayOf(PULSAR_NETWORK_ALIAS)): PulsarContainer = withNetwork(network).withNetworkAliases(*aliases)

/**
 * A v5 client of this broker, built as a service builds one, from an environment: the broker URL, the tests' message size limit of [PulsarTestBrokerSettings.MESSAGE_SIZE_LIMIT],
 * and [settings], which override either, keyed by their names under the root `pulsar`; then [customise].
 */
fun PulsarContainer.client(settings: Map<String, String> = emptyMap(), customise: PulsarClientBuilder.() -> Unit = {}): PulsarClient {

    val configuration = PulsarClientConfiguration(root = "pulsar")
    val environment = mapOf(configuration.brokerUrl.name to pulsarBrokerUrl, configuration.messageSizeLimit.name to PulsarTestBrokerSettings.MESSAGE_SIZE_LIMIT) + settings
    return configuration.newClient(Environment.from(*environment.toList().toTypedArray()), customise)
}

fun PulsarContainer.admin(customise: PulsarAdminBuilder.() -> Unit = {}): PulsarAdmin = PulsarAdmin.builder().serviceHttpUrl(httpServiceUrl).also(customise).build()

val PulsarContainer.networkAlias: String get() = PULSAR_NETWORK_ALIAS

val PulsarContainer.brokerURI: URI get() = URI.create(pulsarBrokerUrl)
val PulsarContainer.httpServiceURI: URI get() = URI.create(httpServiceUrl)