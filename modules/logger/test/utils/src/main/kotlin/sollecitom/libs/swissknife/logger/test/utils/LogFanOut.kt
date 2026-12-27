package sollecitom.libs.swissknife.logger.test.utils

import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggerFactory
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArraySet

/*
 * Sits in front of a factory's logging function and keeps calling it.
 * Captures come and go as listeners, so no test ever swaps the factory's logging function, and nothing needs restoring.
 * If something later replaces the factory's logging function (a service under test configuring logging, say), the next capture puts the fan-out back in front of the replacement.
 * A capture already running when that happens misses what's logged until then.
 */
@PublishedApi
internal class LogFanOut private constructor(@Volatile private var forward: Log) : Log {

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
        fun installedIn(factory: LoggerFactory): LogFanOut {

            val fanOut = installedByFactory.getOrPut(factory) { LogFanOut(forward = factory.loggingFunction) }
            if (factory.loggingFunction !== fanOut) {
                fanOut.forward = factory.loggingFunction
                factory.configure { loggingFunction = fanOut }
            }
            return fanOut
        }
    }
}

@PublishedApi
internal fun LoggerFactory.logFanOut(): LogFanOut = LogFanOut.installedIn(this)
