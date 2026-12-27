package sollecitom.libs.swissknife.logger.core.defaults

import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.Logger
import sollecitom.libs.swissknife.logger.core.LoggerFactory
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.logger.core.implementation.FunctionalLogger
import sollecitom.libs.swissknife.logger.core.implementation.LoggingNameResolver
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Makes loggers that read this factory's current configuration on every call, so configuring it later still changes what loggers made earlier do.
 * [forLoggable] and [forClass] give one logger per name: a class's own `companion object : Loggable()` and any code asking for the logger of one of its instances, or of the class itself, share it.
 */
class DefaultLoggerFactory(defaultLoggingFunction: Log = DefaultLogToConsole) : LoggerFactory {

    @Volatile
    override var loggingFunction: Log = defaultLoggingFunction

    @Volatile
    override var timeNow: () -> Instant = { Clock.System.now() }

    @Volatile
    override var isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean = { true }

    override fun configure(customize: LoggerFactory.Customizer.() -> Unit) {
        customize(Customizer())
    }

    private inner class Customizer : LoggerFactory.Customizer {

        override var loggingFunction: Log
            get() = this@DefaultLoggerFactory.loggingFunction
            set(value) {
                this@DefaultLoggerFactory.loggingFunction = value
            }
        override var timeNow: () -> Instant
            get() = this@DefaultLoggerFactory.timeNow
            set(value) {
                this@DefaultLoggerFactory.timeNow = value
            }
        override var isEnabledForLoggerName: LoggingLevel.(name: String) -> Boolean
            get() = this@DefaultLoggerFactory.isEnabledForLoggerName
            set(value) {
                this@DefaultLoggerFactory.isEnabledForLoggerName = value
            }
    }

    private val loggersByName = ConcurrentHashMap<String, Logger>()
    // Resolving a name reflects on the class, so it's done once per class, however often a logger is asked for.
    private val loggersByClass = object : ClassValue<Logger>() {

        override fun computeValue(type: Class<*>): Logger = loggersByName.computeIfAbsent(LoggingNameResolver.name(type.kotlin), ::logger)
    }

    override fun forClass(type: KClass<*>): Logger = loggersByClass.get(type.java)

    override fun logger(name: String): Logger = FunctionalLogger(name = name, isEnabledForLoggerName = { levelName -> isEnabledForLoggerName.invoke(this, levelName) }, timeNow = { timeNow() }, log = { entry -> loggingFunction.invoke(entry) })
}