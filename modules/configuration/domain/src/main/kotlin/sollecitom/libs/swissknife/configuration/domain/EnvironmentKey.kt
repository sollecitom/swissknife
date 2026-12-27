package sollecitom.libs.swissknife.configuration.domain

import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import java.net.URI
import kotlin.time.Duration

/** A typed lookup. A missing or unreadable value is refused with a [ConfigurationRefused] naming the key, never echoing the value. */
class Key<out T> internal constructor(val name: String, private val read: (String?) -> T) {
    val environmentName: String get() = name.replace('.', '_').replace('-', '_').uppercase()
    operator fun invoke(environment: Environment): T = read(environment[name])

    /** Whether [environment] gives this key a value, rather than leaving it to its default. */
    fun isSetIn(environment: Environment): Boolean = environment[name] != null
}

class KeyType<T : Any>(private val parse: (String) -> T) {
    private fun decode(name: String, value: String): T = try {
        parse(value)
    } catch (_: IllegalArgumentException) {
        throw ConfigurationRefused(listOf(ConfigurationProblem.InvalidValue(name)))
    }

    fun required(name: String) = Key(name) { raw ->
        decode(name, raw ?: throw ConfigurationRefused(listOf(ConfigurationProblem.MissingValue(name))))
    }

    fun optional(name: String) = Key(name) { raw -> raw?.let { decode(name, it) } }
    fun defaulted(name: String, default: T) = Key(name) { raw -> raw?.let { decode(name, it) } ?: default }
}

object EnvironmentKey {
    fun string() = KeyType { value -> value }
    fun javaURI() = KeyType(URI::create)
    fun name() = KeyType(::Name)
    fun password() = KeyType(::Password)
    /** A duration with its unit, such as `30s`, `1m 30s` or `PT30S`. */
    fun duration() = KeyType(Duration::parse)
    /** A whole number, such as a size or a count. */
    fun int() = KeyType(String::toInt)
    private val port = KeyType { RequestedPort(it.toInt()) }
    val servicePort = port.required("service.port")
    val healthPort = port.required("health.port")
    val randomSeed = KeyType(String::toLong).optional("random.seed")
    val instanceNodeName = name().required("instance.node.name")
    val instanceGroupName = name().required("instance.group.name")
}
