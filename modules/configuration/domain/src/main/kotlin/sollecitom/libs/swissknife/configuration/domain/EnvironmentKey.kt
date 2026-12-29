package sollecitom.libs.swissknife.configuration.domain

import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import java.net.URI
import kotlin.time.Duration

/** A typed lookup. A missing or unreadable value is refused with a [ConfigurationRefused] naming the key, never echoing the value. */
class Key<out VALUE> internal constructor(val name: String, private val read: (String?) -> VALUE) {
    val environmentName: String get() = name.replace('.', '_').replace('-', '_').uppercase()
    operator fun invoke(environment: Environment): VALUE = read(environment[name])

    /** Whether [environment] gives this key a value, rather than leaving it to its default. */
    fun isSetIn(environment: Environment): Boolean = environment[name] != null
}

class KeyType<VALUE : Any>(private val parse: (String) -> VALUE) {
    private fun decode(name: String, value: String): VALUE = try {
        parse(value)
    } catch (_: IllegalArgumentException) {
        throw ConfigurationRefused(listOf(ConfigurationProblem.InvalidValue(name)))
    }

    fun required(name: String) = Key(name) { raw ->
        decode(name, raw ?: throw ConfigurationRefused(listOf(ConfigurationProblem.MissingValue(name))))
    }

    fun optional(name: String) = Key(name) { raw -> raw?.let { decode(name, it) } }
    fun defaulted(name: String, default: VALUE) = Key(name) { raw -> raw?.let { decode(name, it) } ?: default }
}

object EnvironmentKey {
    fun string() = KeyType { value -> value }
    fun javaURI() = KeyType(URI::create)
    fun name() = KeyType(::Name)
    fun password() = KeyType(::Password)
    /** A duration with its unit, such as `30s`, `1m 30s` or `PT30S`. */
    fun duration() = KeyType(Duration::parse)
    /** A whole number, such as a count. */
    fun int() = KeyType(String::toInt)
    /** A size with its binary unit, such as `2048B`, `512KiB`, `1MiB` or `1GiB`, read as a count of bytes. A bare number, a fraction and a size too large for a `Long` are refused. */
    fun sizeInBytes() = KeyType(::parseSizeInBytes)
    private val port = KeyType { RequestedPort(it.toInt()) }
    val servicePort = port.required("service.port")
    val healthPort = port.required("health.port")
    val randomSeed = KeyType(String::toLong).optional("random.seed")
    val instanceNodeName = name().required("instance.node.name")
    val instanceGroupName = name().required("instance.group.name")
}

private val sizeWithBinaryUnit = Regex("([0-9]+)(B|KiB|MiB|GiB)")
private val bytesPerBinaryUnit = mapOf("B" to 1L, "KiB" to 1024L, "MiB" to 1024L * 1024, "GiB" to 1024L * 1024 * 1024)

private fun parseSizeInBytes(text: String): Long {

    val (count, unit) = sizeWithBinaryUnit.matchEntire(text)?.destructured ?: throw IllegalArgumentException("not a whole size with a binary unit")
    return try {
        Math.multiplyExact(count.toLong(), bytesPerBinaryUnit.getValue(unit))
    } catch (overflow: ArithmeticException) {
        throw IllegalArgumentException("a size too large to count in bytes", overflow)
    }
}
