package sollecitom.libs.swissknife.pulsar.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Where the configuration of a Pulsar client sits in the environment, under [root]: the broker's URL, the client's timeouts, how long a consumer may wait for a segment to be handed
 * over before it warns, and the largest value it sends. Each has its default here, so the policy shows and any source can change it.
 * Each duration has its unit, such as `30s`, between `1ms` and `Int.MAX_VALUE` milliseconds; the size limit has its binary unit, such as `5MiB`, between `1B` and `1GiB`.
 * A key under [root] that names no setting here is treated as [unknownKeys] says: by default reported, since other software sets keys under a name like `pulsar` (Kubernetes service
 * links set `PULSAR_BROKER_PORT` and the like, Pulsar's own JVM properties sit under `pulsar.`). Keys an earlier version read, `lookup.timeout` and `configuration.*`, fall under it
 * too: Pulsar's v5 client has nothing to give them to.
 */
class PulsarClientConfiguration(val root: String, private val unknownKeys: UnknownKeys = UnknownKeys.Report) {

    /** The URL of the broker the client connects to: `pulsar://` or `pulsar+ssl://`. */
    val brokerUrl = EnvironmentKey.javaURI().required("$root.broker.url")

    /** How long the client waits for a connection to a broker to open. */
    val connectionTimeout = EnvironmentKey.duration().defaulted("$root.connection.timeout", defaultConnectionTimeout)

    /** How long the client waits for an operation, such as creating a producer, sending a message or looking up a topic, before it fails. */
    val operationTimeout = EnvironmentKey.duration().defaulted("$root.operation.timeout", defaultOperationTimeout)

    /**
     * How long a consumer's subscribe may be refused as busy before it warns: another consumer still holds the segment, or two live instances share a name.
     * Its right value follows the broker's consumer session grace period, which the client can't read.
     */
    val consumerHandOverLimit = EnvironmentKey.duration().defaulted("$root.consumer.hand.over.limit", defaultConsumerHandOverLimit)

    /**
     * The largest value, in bytes, the client's producers send, before compression. Its consumers accept up to the larger of it and the broker's `maxMessageSize`, from any
     * producer, so a limit below the broker's bounds only what the client's own producers write. Raise it together with the broker's `maxMessageSize`, every broker first.
     */
    val messageSizeLimit = EnvironmentKey.sizeInBytes().defaulted("$root.message.size.limit", defaultMessageSizeLimit)

    /** The client's settings in [environment], each at its default unless the environment sets it. Refuses, naming every problem at once, a broker URL of another scheme and a value outside its range. */
    fun settings(environment: Environment): PulsarClientSettings {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = setOf(brokerUrl, connectionTimeout, operationTimeout, consumerHandOverLimit, messageSizeLimit), unknownKeys = unknownKeys)
        val brokerUrl = problems.acceptedBrokerUrl(environment)
        val connectionTimeout = problems.within(connectionTimeout, environment, accepted = durationsInWholeMilliseconds)
        val operationTimeout = problems.within(operationTimeout, environment, accepted = durationsInWholeMilliseconds)
        val consumerHandOverLimit = problems.within(consumerHandOverLimit, environment, accepted = durationsInWholeMilliseconds)
        val messageSizeLimit = problems.within(messageSizeLimit, environment, accepted = acceptedMessageSizeLimits)
        problems.reportAndRefuseIfAny()
        return PulsarClientSettings(brokerUrl!!, connectionTimeout!!, operationTimeout!!, consumerHandOverLimit!!, messageSizeLimit!!)
    }

    private fun ConfigurationProblems.acceptedBrokerUrl(environment: Environment): URI? = collecting { brokerUrl(environment) }?.let { url ->
        when (url.scheme) {
            in acceptedBrokerSchemes -> url
            else -> null.also { add(OutOfRange(setting = brokerUrl.name, value = url.toString(), accepts = acceptedBrokerSchemes.joinToString(separator = " or ") { "`$it://`" })) }
        }
    }

    companion object {

        /** How long a client waits for a connection to a broker to open, unless configured otherwise. */
        val defaultConnectionTimeout: Duration = 30.seconds

        /** How long a client waits for an operation, unless configured otherwise. */
        val defaultOperationTimeout: Duration = 30.seconds

        /** How long a consumer's subscribe may be refused as busy before it warns, unless configured otherwise: twice the broker's default consumer session grace period of a minute. */
        val defaultConsumerHandOverLimit: Duration = 2.minutes

        /** The largest value a client sends, unless configured otherwise: Pulsar's default broker limit, 5 MiB, so by default the client's limit is the broker's, which its consumers accept. */
        const val defaultMessageSizeLimit: Long = 5L * 1024 * 1024

        /**
         * The message size limits a client accepts: at least a byte, since Pulsar reads 0 as no limit on what it decompresses, and at most a GiB, far beyond any broker's frame,
         * so a mistyped unit is refused.
         */
        val acceptedMessageSizeLimits: ClosedRange<Long> = 1L..1024L * 1024 * 1024

        // The schemes Pulsar's binary protocol connects with.
        private val acceptedBrokerSchemes = listOf("pulsar", "pulsar+ssl")
    }
}
