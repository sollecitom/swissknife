package sollecitom.libs.swissknife.ddd.domain

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.domain.text.OutsideText
import sollecitom.libs.swissknife.core.domain.versioning.IntVersion
import sollecitom.libs.swissknife.core.domain.versioning.Versioned

/** Base type for versioned domain occurrences (events, commands, queries). Each has a [Type] with a name and version. */
sealed interface Happening : Versioned<IntVersion> {

    val type: Type
    override val version: IntVersion get() = type.version

    /** A versioned type identifier for a [Happening], serialized as "name--vN". */
    data class Type(val name: Name, override val version: IntVersion) : Versioned<IntVersion> {

        val stringValue = "${name.value}$VERSION_SEPARATOR${version.value}"

        companion object {

            private const val VERSION_SEPARATOR = "--v"

            /** Reads a type written as `<name>--v<version>`. Throws [IllegalStateException] for anything else, quoting the value escaped and capped, since it usually came from outside. */
            fun parse(stringValue: String): Type {

                val separator = stringValue.lastIndexOf(VERSION_SEPARATOR)
                check(separator >= 0) { "Not a happening type, which reads <name>$VERSION_SEPARATOR<version>: ${OutsideText.forLogs(stringValue)}" }
                val name = stringValue.substring(0, separator)
                check(name.isNotBlank()) { "A happening type's name can't be blank: ${OutsideText.forLogs(stringValue)}" }
                val version = stringValue.substring(separator + VERSION_SEPARATOR.length).toIntOrNull()?.takeIf { it > 0 }
                checkNotNull(version) { "A happening type's version is a whole number above zero: ${OutsideText.forLogs(stringValue)}" }
                return Type(Name(name), IntVersion(version))
            }
        }
    }

    companion object
}