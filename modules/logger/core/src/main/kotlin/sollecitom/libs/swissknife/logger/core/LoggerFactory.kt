package sollecitom.libs.swissknife.logger.core

import kotlin.time.Instant

/** Factory for creating [Logger] instances. Supports runtime reconfiguration via [configure]. */
interface LoggerFactory {

    val loggingFunction: Log
    val timeNow: () -> Instant
    val isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean

    fun configure(customize: Customizer.() -> Unit)

    /** The logger named after the class of [loggable]: a companion object is named after the class it belongs to, and an anonymous object after the class declaring it. */
    fun forLoggable(loggable: Any): Logger

    fun logger(name: String): Logger

    interface Customizer {
        var loggingFunction: Log
        var timeNow: () -> Instant
        var isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean
    }
}