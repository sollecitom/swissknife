package sollecitom.libs.swissknife.logger.test.utils

import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggerFactory
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArraySet

/*
 * Sits in front of the logging function a factory had when the first capture started, and keeps calling it.
 * Captures come and go as listeners, so no test ever swaps the factory's logging function, and nothing needs restoring.
 * Something that later replaces the factory's logging function, instead of wrapping it, disconnects every capture.
 */
@PublishedApi
internal class LogFanOut private constructor(private val forward: Log) : Log {

    private val captures = CopyOnWriteArraySet<Capture>()

    override fun invoke(entry: LogEntry) {

        captures.forEach { capture -> capture.offer(entry) }
        forward(entry)
    }

    fun startCapturing(loggerName: String): Capture = Capture(loggerName).also(captures::add)

    inner class Capture(private val loggerName: String) {

        private val captured = ConcurrentLinkedQueue<LogEntry>()

        val entries: List<LogEntry> get() = captured.toList()

        fun stop() {

            captures -= this
        }

        internal fun offer(entry: LogEntry) {

            if (entry.loggerName == loggerName) {
                captured += entry
            }
        }
    }

    companion object {

        // Weak, so a factory made for one test doesn't outlive it.
        private val installedByFactory = WeakHashMap<LoggerFactory, LogFanOut>()

        @Synchronized
        fun installedIn(factory: LoggerFactory): LogFanOut = installedByFactory.getOrPut(factory) { factory.install() }

        private fun LoggerFactory.install(): LogFanOut = LogFanOut(forward = loggingFunction).also { fanOut -> configure { loggingFunction = fanOut } }
    }
}

@PublishedApi
internal fun LoggerFactory.logFanOut(): LogFanOut = LogFanOut.installedIn(this)
