package sollecitom.libs.swissknife.logger.test.utils

import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggerFactory

/** What an action returned, and the entries one logger logged while it ran, in the order they were logged. */
data class CapturedLogs<out RESULT>(val result: RESULT, val entries: List<LogEntry>) {

    companion object
}

/**
 * Runs [action], capturing the entries logged under [loggerName], from any thread, by loggers [factory] makes, while it runs.
 * Each capture sees only its own logger's entries, so tests capturing different loggers can run at the same time; two captures of the same logger at once both see its entries.
 * Captured entries still reach the factory's logging function, so they still show in the output. Entries the factory's level filter drops are never logged, so they're never captured.
 * Nothing needs restoring afterwards: the first capture puts a listener in front of the factory's logging function, once, and it stays.
 */
inline fun <RESULT> withCapturedLogs(loggerName: String, factory: LoggerFactory = JvmLoggerFactory, action: () -> RESULT): CapturedLogs<RESULT> {

    val capture = factory.logFanOut().startCapturing(loggerName)
    val result = try {
        action()
    } finally {
        capture.stop()
    }
    return CapturedLogs(result = result, entries = capture.entries)
}

/** Runs [action], capturing what [loggable]'s logger logs while it runs: the logger named after its class, which its own companion object and code acting on it share. As [withCapturedLogs] does for a logger name. */
inline fun <RESULT> withCapturedLogsOf(loggable: Any, factory: LoggerFactory = JvmLoggerFactory, action: () -> RESULT): CapturedLogs<RESULT> = withCapturedLogs(loggerName = factory.forLoggable(loggable).name, factory = factory, action = action)
