package sollecitom.libs.swissknife.logger.core.loggable

import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.Logger
import sollecitom.libs.swissknife.logger.core.implementation.LoggingNameResolver

/**
 * Contract for types that provide logger access.
 * By default the [logger] is named after the runtime class of the instance, so code shared across types logs under the name of the instance it acts on.
 */
interface LoggableType {

    val logger: Logger get() = loggersByClass.get(this::class.java)

    fun logger(): Logger = logger

    fun logger(name: String): Logger = JvmLoggerFactory.logger(name)
}

// One logger per class, so reading the default logger stays cheap however often it's read.
private val loggersByClass = object : ClassValue<Logger>() {

    override fun computeValue(type: Class<*>): Logger = JvmLoggerFactory.logger(LoggingNameResolver.name(type.kotlin))
}
