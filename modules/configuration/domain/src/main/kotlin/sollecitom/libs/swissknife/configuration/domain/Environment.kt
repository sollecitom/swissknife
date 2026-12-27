package sollecitom.libs.swissknife.configuration.domain

/** Read-only configuration. Names are case-insensitive, with dots, underscores and hyphens equivalent. */
interface Environment {
    operator fun get(name: String): String?
    fun keys(): Set<String>

    companion object {
        val EMPTY: Environment = from()

        fun from(vararg entries: Pair<String, String>): Environment = Values(entries.toMap())

        /** JVM properties take precedence over process variables after key normalization. */
        fun from(properties: java.util.Properties, variables: Map<String, String>): Environment =
            Values(variables, properties.stringPropertyNames().associateWith { properties.getProperty(it) })

        fun from(entries: Map<out Key<*>, String>): Environment = Values(entries.mapKeys { it.key.name })
    }
}

private class Values(entries: Map<String, String>, overrides: Map<String, String> = emptyMap()) : Environment {
    private val values = entries.mapKeys { normalise(it.key) } + overrides.mapKeys { normalise(it.key) }
    override fun get(name: String): String? = values[normalise(name)]
    override fun keys(): Set<String> = values.keys
    private fun normalise(name: String) = name.normalisedConfigurationName()
}

/** The one spelling of a configuration name, so `pulsar.broker.url`, `PULSAR_BROKER_URL` and `pulsar-broker-url` are the same name. */
internal fun String.normalisedConfigurationName() = lowercase().replace('.', '-').replace('_', '-')
