package sollecitom.libs.swissknife.logger.extensions

import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.Logger

/** The logger named after this object's class: the same logger the class's own `companion object : Loggable()` uses. For code that logs on behalf of the object it acts on. */
val Any.logger: Logger get() = JvmLoggerFactory.forLoggable(this)
