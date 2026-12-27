package sollecitom.libs.swissknife.logging.standard.configuration

import java.util.Locale.ROOT

/** How log entries are written: as plain text, or as JSON. */
enum class LogFormat {
    PLAIN, JSON;

    /** How the logging format setting names this format, such as `json`. */
    val configurationValue: String get() = name.lowercase(ROOT)
}
