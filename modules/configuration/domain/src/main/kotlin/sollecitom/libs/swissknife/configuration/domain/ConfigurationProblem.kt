package sollecitom.libs.swissknife.configuration.domain

import java.util.Objects

/** A problem found reading configuration, naming the setting or key it's about; it prints as a sentence saying so, never printing a value it was given unless it's a bound it falls outside. */
sealed interface ConfigurationProblem {

    /** A setting with no default that nothing sets. */
    data class MissingValue(val setting: String) : ConfigurationProblem {
        override fun toString() = "missing configuration value for '$setting'"
    }

    /** A value its setting can't read, such as a duration without its unit; the value itself isn't kept, since it may be a secret. */
    data class InvalidValue(val setting: String) : ConfigurationProblem {
        override fun toString() = "invalid configuration value for '$setting'"
    }

    /** A value its setting reads but doesn't accept, such as a timeout of zero, with the values it [accepts]. */
    data class OutOfRange(val setting: String, val value: String, val accepts: String) : ConfigurationProblem {
        override fun toString() = "'$setting' must be $accepts but was $value"
    }

    /** A key under [root], as the environment spells it, that names no setting there. */
    data class UnknownSetting(val key: String, val root: String) : ConfigurationProblem {
        override fun toString() = "'$key' names no setting under '$root'"
    }

    /** A setting or option its reader refuses whatever its value, or a value it refuses for a [reason] a range can't state, such as a file that can't be read; the value itself isn't kept. */
    data class NotAccepted(val setting: String, val reason: String) : ConfigurationProblem {
        override fun toString() = "'$setting' isn't accepted: $reason"
    }

    /** One setting given twice, by its [setting] name and by [otherName], such as a library's own name for it. */
    data class SetTwice(val setting: String, val otherName: String) : ConfigurationProblem {
        override fun toString() = "'$setting' and '$otherName' set the same setting: set only '$setting'"
    }

    // The cases below are plain classes with equality written by hand, so a property can be added without breaking a compiled caller (compatibility rule 7); the cases above follow in the data-class sweep.

    /** One setting given twice within one [source], such as a file: by [key] and by [otherKey], as the source spells them, which are the same key when it's written twice. */
    class SetTwiceInSource(val source: String, val key: String, val otherKey: String) : ConfigurationProblem {
        override fun equals(other: Any?) = other is SetTwiceInSource && source == other.source && key == other.key && otherKey == other.otherKey
        override fun hashCode() = Objects.hash(source, key, otherKey)
        override fun toString() = when (key) {
            otherKey -> "'$key' is set twice in '$source': set it once"
            else -> "'$key' and '$otherKey' in '$source' set the same setting: set only one of them"
        }
    }

    /**
     * A [source] of configuration, such as a file, that can't be read as configuration, for one of a fixed set of [reason]s, at [position] when the problem has one.
     * It keeps nothing the source holds, not even a parser's message, which can quote the source's text, a secret included.
     */
    class UnreadableSource(val source: String, val reason: Reason, val position: Position? = null) : ConfigurationProblem {
        override fun equals(other: Any?) = other is UnreadableSource && source == other.source && reason == other.reason && position == other.position
        override fun hashCode() = Objects.hash(source, reason, position)
        override fun toString() = "'$source' can't be read as configuration${position?.let { " at line ${it.line}, column ${it.column}" }.orEmpty()}: ${reason.description}"

        /** Why a source can't be read, each one a fixed phrase. */
        enum class Reason(val description: String) {
            NOT_FOUND("there's nothing there"),
            CANNOT_OPEN("it can't be opened or read"),
            NOT_YAML("it isn't valid YAML"),
            NOT_A_MAP("its top level isn't a map of settings"),
            TOO_LARGE("it's over the parser's limits on size or nesting"),
        }

        /** Where in a source a problem is: its [line] and [column], both counted from 1. */
        class Position(val line: Int, val column: Int) {
            override fun equals(other: Any?) = other is Position && line == other.line && column == other.column
            override fun hashCode() = Objects.hash(line, column)
            override fun toString() = "Position(line=$line, column=$column)"
        }
    }
}
