package sollecitom.libs.swissknife.configuration.http4k

import org.http4k.config.Environment as HttpEnvironment
import sollecitom.libs.swissknife.configuration.domain.Environment
import java.util.Properties

/** The process's configuration: its sources, the earlier winning, then JVM properties, OS variables and the supplied defaults. Configuration files become sources through `configuration-yaml`. */
object StandardEnvironment {

    /** The process's configuration: [sources], the earlier winning, then its JVM properties, its environment variables and [defaultConfiguration]. */
    operator fun invoke(sources: List<Environment> = emptyList(), defaultConfiguration: Environment = Environment.EMPTY): Environment = invoke(sources, defaultConfiguration, jvmProperties = System.getProperties(), variables = System.getenv())

    /** The configuration of [sources], the earlier winning, then [jvmProperties], [variables] and [defaultConfiguration], layered as a process's are; a test passes its own instead of the process's. */
    operator fun invoke(sources: List<Environment>, defaultConfiguration: Environment, jvmProperties: Properties, variables: Map<String, String>): Environment {
        // Built through http4k's own Environment factories: touching its MapEnvironment first fails initialising their classes.
        val standard = HttpEnvironment.from(jvmProperties.stringPropertyNames().associateWith(jvmProperties::getProperty)) overrides HttpEnvironment.from(variables) overrides defaultConfiguration.asHttp4kEnvironment()
        val composed = sources.foldRight(standard) { source, fallback -> source.asHttp4kEnvironment() overrides fallback }
        return Http4kEnvironment(composed)
    }
}

private class Http4kEnvironment(private val delegate: HttpEnvironment) : Environment {
    override fun get(name: String): String? = delegate[name]
    override fun keys(): Set<String> = delegate.keys().toSet()
}

// Any Environment can be a source, so a key it lists but has no value for is left out, instead of failing.
private fun Environment.asHttp4kEnvironment(): HttpEnvironment = HttpEnvironment.from(keys().mapNotNull { key -> get(key)?.let { value -> key to value } }.toMap())
