package sollecitom.libs.swissknife.configuration.http4k

import org.http4k.config.Environment as HttpEnvironment
import org.http4k.config.MapEnvironment
import org.http4k.format.JacksonYaml
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.resource.utils.ResourceLoader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader

/** First file wins, then JVM properties, OS variables and the supplied defaults. */
object StandardEnvironment {
    operator fun invoke(additionalExternalConfigFiles: List<File> = emptyList(), defaultConfiguration: Environment = Environment.EMPTY): Environment {
        val defaults = defaultConfiguration.keys().associateWith { defaultConfiguration[it]!! }
        val standard = HttpEnvironment.JVM_PROPERTIES overrides HttpEnvironment.ENV overrides MapEnvironment.from(defaults.toProperties())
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
