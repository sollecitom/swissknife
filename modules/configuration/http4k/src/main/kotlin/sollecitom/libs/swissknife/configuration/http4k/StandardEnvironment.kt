package sollecitom.libs.swissknife.configuration.http4k

import org.http4k.config.Environment as HttpEnvironment
import org.http4k.config.MapEnvironment
import org.http4k.format.JacksonYaml
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.resource.utils.ResourceLoader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Properties

/** First file wins, then JVM properties, OS variables and the supplied defaults. */
object StandardEnvironment {

    /** The process's configuration: [additionalExternalConfigFiles], first wins, then its JVM properties, its environment variables and [defaultConfiguration]. */
    operator fun invoke(additionalExternalConfigFiles: List<File> = emptyList(), defaultConfiguration: Environment = Environment.EMPTY): Environment = invoke(additionalExternalConfigFiles, defaultConfiguration, jvmProperties = System.getProperties(), variables = System.getenv())

    /** The configuration of [additionalExternalConfigFiles], first wins, then [jvmProperties], [variables] and [defaultConfiguration], layered as a process's are; a test passes its own instead of the process's. */
    operator fun invoke(additionalExternalConfigFiles: List<File>, defaultConfiguration: Environment, jvmProperties: Properties, variables: Map<String, String>): Environment {
        val defaults = defaultConfiguration.keys().associateWith { defaultConfiguration[it]!! }
        // Built through http4k's own Environment factories: touching its MapEnvironment first fails initialising their classes.
        val standard = HttpEnvironment.from(jvmProperties.stringPropertyNames().associateWith(jvmProperties::getProperty)) overrides HttpEnvironment.from(variables) overrides HttpEnvironment.from(defaults)
        val composed = additionalExternalConfigFiles.foldRight(standard) { file, fallback ->
            file.inputStream().use(::yaml) overrides fallback
        }
        return Http4kEnvironment(composed)
    }

    fun fromYamlResource(resourceName: String): Environment =
        ResourceLoader.openAsStream(resourceName).use(::fromYaml)

    fun fromYaml(input: InputStream): Environment = Http4kEnvironment(yaml(input))
}

private class Http4kEnvironment(private val delegate: HttpEnvironment) : Environment {
    override fun get(name: String): String? = delegate[name]
    override fun keys(): Set<String> = delegate.keys().toSet()
}

private fun yaml(input: InputStream): HttpEnvironment {
    val map = JacksonYaml.asA<Map<String, Any>>(InputStreamReader(input).use { it.readText() })

    fun Map<*, *>.flatten(): List<Pair<String, String>> {
        fun convert(key: Any?, value: Any?): List<Pair<String, String>> {
            val keyString = (key ?: "").toString()

            return when (value) {
                is List<*> -> listOf(keyString to value.flatMap { convert(null, it) }.joinToString(",") { it.second })
                is Map<*, *> -> value.flatten().map { "$keyString.${it.first}" to it.second }
                else -> listOf((keyString to (value ?: "").toString()))
            }
        }

        return entries.fold(listOf()) { acc, (key, value) -> acc + convert(key, value) }
    }

    return MapEnvironment.from(map.flatten().toMap().toProperties())
}
