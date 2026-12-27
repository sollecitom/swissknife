package sollecitom.libs.swissknife.logger.core

import kotlin.reflect.KClass
import kotlin.time.Instant

/** Factory for creating [Logger] instances. Supports runtime reconfiguration via [configure]. */
interface LoggerFactory {

    val loggingFunction: Log
    val timeNow: () -> Instant
    val isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean

    fun configure(customize: Customizer.() -> Unit)

    /** The logger named after the class of [loggable]: a companion object is named after the class it belongs to, and an anonymous object after the class declaring it. */
    fun forLoggable(loggable: Any): Logger = forClass(loggable::class)

    /** The logger named after [type], as [forLoggable] names it for an instance of [type]. For code logging on behalf of a component under the name of a type it stands for, such as a third-party interface. */
    fun forClass(type: KClass<*>): Logger

    fun logger(name: String): Logger

    interface Customizer {
        var loggingFunction: Log
        var timeNow: () -> Instant
        var isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean
    }
}