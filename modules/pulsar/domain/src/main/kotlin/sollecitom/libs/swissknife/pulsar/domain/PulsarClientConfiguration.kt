package sollecitom.libs.swissknife.pulsar.domain

import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.configurationPropertiesUnderRoot
import kotlin.time.Duration.Companion.seconds

/** Where the configuration of a Pulsar client sits in the environment, under [root]: the broker's URL, and Pulsar's own client settings. */
class PulsarClientConfiguration(val root: String) {

    val brokerUrl = EnvironmentKey.javaURI().required("$root.broker.url")
    val settingsRoot = "$root.configuration"

    /** Pulsar's client settings: the [defaultSettings], overridden by any of [PulsarClientSettings.names] set in [environment]. Refuses a setting Pulsar doesn't know. */
    fun settings(environment: Environment): Map<String, String> = defaultSettings + environment.configurationPropertiesUnderRoot(root = settingsRoot, knownNames = PulsarClientSettings.names)

    companion object {

        /**
         * The values the client settings take unless the environment sets them, declared here so the policy shows.
         * The lookup timeout is set explicitly, aligned with the operation timeout: once settings are loaded, Pulsar no longer derives it from the operation timeout, so changing only the operation timeout would leave lookups, readiness checks among them, bound by the previous value.
         */
        val defaultSettings: Map<String, String> = mapOf(
            "connectionTimeoutMs" to 30.seconds.inWholeMilliseconds.toString(),
            "operationTimeoutMs" to 30.seconds.inWholeMilliseconds.toString(),
            "lookupTimeoutMs" to 30.seconds.inWholeMilliseconds.toString(),
        )
    }
}
