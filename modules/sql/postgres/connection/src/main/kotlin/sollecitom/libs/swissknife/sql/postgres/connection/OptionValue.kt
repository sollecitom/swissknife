package sollecitom.libs.swissknife.sql.postgres.connection

import java.io.File

/** What an accepted URL query option's value must be; a refusal says so without repeating the value, which may be a secret. */
internal sealed interface OptionValue {

    /** Why [value] is refused, one reason per problem, or none if it's accepted. */
    fun refusals(value: String): List<String>

    /** Exactly one of [choices], as the driver spells them. */
    class OneOf(private val choices: List<String>) : OptionValue {

        override fun refusals(value: String) = if (value in choices) emptyList() else listOf("must be one of ${choices.joinToString()}")
    }

    /** `true` or `false`: an empty value, which the driver reads as `true` for `ssl`, is refused with the rest. */
    data object TrueOrFalse : OptionValue {

        override fun refusals(value: String) = if (value in setOf("true", "false")) emptyList() else listOf("must be true or false")
    }

    /** A whole number of at least [atLeast]. */
    class WholeNumber(private val atLeast: Int) : OptionValue {

        override fun refusals(value: String) = if ((value.toIntOrNull() ?: Int.MIN_VALUE) >= atLeast) emptyList() else listOf("must be a whole number of at least $atLeast")
    }

    /** The path of a file this process can read. */
    data object ReadableFile : OptionValue {

        override fun refusals(value: String) = File(value).let { if (it.isFile && it.canRead()) emptyList() else listOf("must name a file this process can read") }
    }

    /** Anything but nothing. */
    data object NotEmpty : OptionValue {

        override fun refusals(value: String) = if (value.isNotEmpty()) emptyList() else listOf("must not be empty")
    }

    /** A name for the server's sessions and logs: not blank, and short enough that Postgres keeps it whole. */
    data object ApplicationName : OptionValue {

        override fun refusals(value: String) = if (value.isNotBlank() && value.toByteArray().size <= MAX_APPLICATION_NAME_BYTES) emptyList() else listOf("must not be blank, and at most $MAX_APPLICATION_NAME_BYTES bytes, beyond which Postgres cuts it short")

        // Postgres keeps names of at most this many bytes, cutting longer ones short.
        private const val MAX_APPLICATION_NAME_BYTES = 63
    }

    /**
     * Server settings for each session, as `-c name=value` pairs, split as the server splits them: at spaces, a backslash keeping the character after it.
     * A setting something downstream overrides, or that does nothing at start-up, is refused naming what to set instead.
     */
    class ServerSettings(private val names: ConnectionSettingNames) : OptionValue {

        override fun refusals(value: String): List<String> {

            if (value.looksLikeR2dbcSettings()) { return listOf("is in R2DBC's form, name=value;name=value: write it as '${value.asServerSettings()}'") }
            val settings = value.serverSettings() ?: return listOf("must be server settings as -c name=value pairs, separated by spaces")
            return settings.mapNotNull { setting -> refusedSettings[setting.normalisedServerSettingName()]?.let { reason -> "the server setting $setting $reason" } }
        }

        private val refusedSettings: Map<String, String> = mapOf(
            "timezone" to "is overridden by the driver, which sends the JVM's time zone at start-up",
            "application_name" to "is overridden by the driver: set the URL's ApplicationName instead",
            "datestyle" to "is overridden by the driver, which sends ISO at start-up",
            "client_encoding" to "is overridden by the driver, which sends UTF8 at start-up",
            "search_path" to "duplicates the URL's currentSchema, which wins when both are given: set currentSchema instead",
            "statement_timeout" to "is overridden by the client, which sets it on each new connection: set '${names.statementTimeout}' instead",
            "idle_in_transaction_session_timeout" to "is overridden by the client, which sets it on each new connection: set '${names.transactionIdleTimeout}' instead",
            "transaction_isolation" to "applies only inside a transaction, so it does nothing at start-up: set default_transaction_isolation instead",
            "transaction_read_only" to "applies only inside a transaction, so it does nothing at start-up: set default_transaction_read_only instead",
            "transaction_deferrable" to "applies only inside a transaction, so it does nothing at start-up: set default_transaction_deferrable instead",
            "extra_float_digits" to "is overridden by the driver on servers before Postgres 12, and at 0 or less it rounds the floating-point text the client's rows are read from",
        )

        // The names of the settings in [this], or nothing if it isn't a list of server settings.
        private fun String.serverSettings(): List<String>? {

            val words = serverOptionWords()
            val settings = mutableListOf<String>()
            var index = 0
            while (index < words.size) {
                val word = words[index]
                val setting = when {
                    word == "-c" -> words.getOrNull(++index)
                    word.startsWith("--") -> word.removePrefix("--")
                    word.startsWith("-c") -> word.removePrefix("-c")
                    else -> null
                }
                val name = setting?.substringBefore('=', missingDelimiterValue = "")
                if (name.isNullOrEmpty()) { return null }
                settings += name
                index++
            }
            return settings
        }

        // Splits [this] as the server splits its `options` start-up parameter: at whitespace, except where a backslash keeps the next character.
        private fun String.serverOptionWords(): List<String> {

            val words = mutableListOf<String>()
            val word = StringBuilder()
            var escaped = false
            for (character in this) {
                when {
                    escaped -> word.append(character).also { escaped = false }
                    character == '\\' -> escaped = true
                    character.isWhitespace() -> if (word.isNotEmpty()) { words += word.toString().also { word.clear() } }
                    else -> word.append(character)
                }
            }
            if (word.isNotEmpty()) { words += word.toString() }
            return words
        }

        private fun String.looksLikeR2dbcSettings() = !trimStart().startsWith("-") && contains('=')

        private fun String.asServerSettings() = split(';').filter(String::isNotBlank).joinToString(separator = " ") { "-c ${it.trim()}" }

        // The server reads names in any case, and `--name` with dashes for underscores.
        private fun String.normalisedServerSettingName() = lowercase().replace('-', '_')
    }
}
