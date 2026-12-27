package sollecitom.libs.swissknife.pulsar.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.configurationPropertiesUnderRoot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Where the configuration of a Pulsar client sits in the environment, under [root]: the broker's URL, the client's timeouts, and any other of Pulsar's own client settings under [settingsRoot].
 * Each timeout is a duration with its unit, such as `30s`, and has its default here, so the policy shows and any source can change it.
 */
class PulsarClientConfiguration(val root: String) {

    /** The URL of the broker the client connects to. */
    val brokerUrl = EnvironmentKey.javaURI().required("$root.broker.url")

    /** How long the client waits for a connection to a broker to open. */
    val connectionTimeout = EnvironmentKey.duration().defaulted("$root.connection.timeout", defaultConnectionTimeout)

    /** How long the client waits for an operation, such as creating a producer or sending a message, before it fails. */
    val operationTimeout = EnvironmentKey.duration().defaulted("$root.operation.timeout", defaultOperationTimeout)

    /**
     * How long the client waits for a topic lookup, readiness checks among them, before it fails.
     * It's a setting of its own, never derived from the [operationTimeout], so changing one leaves the other where it was.
     */
    val lookupTimeout = EnvironmentKey.duration().defaulted("$root.lookup.timeout", defaultLookupTimeout)

    /** Where Pulsar's own client settings that have no key here sit, under the names Pulsar's `ClientBuilder.loadConf` accepts, such as `pulsar.configuration.numIoThreads`. */
    val settingsRoot = "$root.configuration"

    /**
     * The client's settings in [environment], each typed one at its default unless the environment sets it.
     * Refuses, naming every problem at once, a key under [root] that names no setting here, a setting Pulsar doesn't know, a timeout that isn't positive or is too long for Pulsar, and a setting given both by its key here and by Pulsar's own name under [settingsRoot].
     * A setting given only by Pulsar's own name, a timeout in milliseconds, still applies.
     */
    fun settings(environment: Environment): PulsarClientSettings {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = setOf(brokerUrl, connectionTimeout, operationTimeout, lookupTimeout), nestedRoots = setOf(settingsRoot))
        val given = problems.collecting { environment.configurationPropertiesUnderRoot(root = settingsRoot, knownNames = PulsarClientSettings.names) }.orEmpty()
        val brokerUrl = problems.brokerUrl(environment, given)
        val connectionTimeout = problems.timeout(connectionTimeout, CONNECTION_TIMEOUT_NAME, environment, given)
        val operationTimeout = problems.timeout(operationTimeout, OPERATION_TIMEOUT_NAME, environment, given)
        val lookupTimeout = problems.timeout(lookupTimeout, LOOKUP_TIMEOUT_NAME, environment, given)
        problems.refuseIfAny()
        return PulsarClientSettings(brokerUrl!!, connectionTimeout!!, operationTimeout!!, lookupTimeout!!, otherSettings = given - typedPulsarNames)
    }

    private fun ConfigurationProblems.brokerUrl(environment: Environment, given: Map<String, String>) = when {
        SERVICE_URL_NAME in given && brokerUrl.isSetIn(environment) -> null.also { add(givenTwice(brokerUrl, SERVICE_URL_NAME)) }
        else -> collecting { brokerUrl(environment) }
    }

    private fun ConfigurationProblems.timeout(key: Key<Duration>, pulsarName: String, environment: Environment, given: Map<String, String>): Duration? {

        val givenInMilliseconds = given[pulsarName] ?: return collecting { key(environment) }?.let { accepted(it, key.name) }
        if (key.isSetIn(environment)) {
            return null.also { add(givenTwice(key, pulsarName)) }
        }
        val name = "$settingsRoot.$pulsarName"
        val timeout = givenInMilliseconds.toLongOrNull()?.milliseconds ?: return null.also { add("invalid configuration value for '$name'") }
        return accepted(timeout, name)
    }

    private fun ConfigurationProblems.accepted(timeout: Duration, name: String): Duration? = when {
        timeout.isPositive() && timeout <= longestTimeout -> timeout
        else -> null.also { add("'$name' must be positive and at most $longestTimeout but was $timeout") }
    }

    private fun givenTwice(key: Key<*>, pulsarName: String) = "'${key.name}' and '$settingsRoot.$pulsarName' set the same setting: set only '${key.name}'"

    companion object {

        /** How long a client waits for a connection to a broker to open, unless configured otherwise. */
        val defaultConnectionTimeout: Duration = 30.seconds

        /** How long a client waits for an operation, unless configured otherwise. */
        val defaultOperationTimeout: Duration = 30.seconds

        /** How long a client waits for a topic lookup, unless configured otherwise: the same as the [defaultOperationTimeout], stated on its own since Pulsar doesn't derive one from the other once settings are loaded. */
        val defaultLookupTimeout: Duration = defaultOperationTimeout

        // Pulsar takes its timeouts as a whole number of milliseconds that fits in an Int.
        private val longestTimeout: Duration = Int.MAX_VALUE.milliseconds

        // Pulsar's own names for the settings that have typed keys here.
        private const val SERVICE_URL_NAME = "serviceUrl"
        private const val CONNECTION_TIMEOUT_NAME = "connectionTimeoutMs"
        private const val OPERATION_TIMEOUT_NAME = "operationTimeoutMs"
        private const val LOOKUP_TIMEOUT_NAME = "lookupTimeoutMs"
        private val typedPulsarNames = setOf(SERVICE_URL_NAME, CONNECTION_TIMEOUT_NAME, OPERATION_TIMEOUT_NAME, LOOKUP_TIMEOUT_NAME)
    }
}
