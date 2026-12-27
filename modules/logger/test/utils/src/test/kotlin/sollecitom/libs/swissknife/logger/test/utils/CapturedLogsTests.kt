package sollecitom.libs.swissknife.logger.test.utils

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.defaults.DefaultLoggerFactory
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.concurrent.thread

@TestInstance(PER_CLASS)
class CapturedLogsTests {

    @Test
    fun `capturing what a logger logs`() {

        val factory = DefaultLoggerFactory(defaultLoggingFunction = {})
        val logger = factory.logger(LOGGER_NAME)
        logger.info { "Before" }

        val (result, logs) = withCapturedLogs(loggerName = LOGGER_NAME, factory = factory) {
            logger.info { "During" }
            factory.logger(OTHER_LOGGER_NAME).info { "Elsewhere" }
            RESULT
        }
        logger.info { "After" }

        assertThat(result).isEqualTo(RESULT)
        assertThat(logs).hasMessagesContaining("During")
    }

    @Test
    fun `capturing logs that the output also receives`() {

        val output = ConcurrentLinkedQueue<LogEntry>()
        val factory = DefaultLoggerFactory(defaultLoggingFunction = Log(output::add))

        val (_, logs) = withCapturedLogs(loggerName = LOGGER_NAME, factory = factory) { factory.logger(LOGGER_NAME).info { "Shown" } }

        assertThat(output.toList()).containsExactly(*logs.toTypedArray())
    }

    @Test
    fun `capturing different loggers at the same time`() {

        val factory = DefaultLoggerFactory(defaultLoggingFunction = {})
        val bothCapturing = CyclicBarrier(2)
        val bothLogged = CyclicBarrier(2)
        val captured = ConcurrentLinkedQueue<CapturedLogs<*>>()
        fun captureWhileTheOtherDoes(loggerName: String) = thread {
            val capture = withCapturedLogs(loggerName = loggerName, factory = factory) {
                bothCapturing.await(LONG_ENOUGH_SECONDS, SECONDS)
                factory.logger(loggerName).info { loggerName }
                bothLogged.await(LONG_ENOUGH_SECONDS, SECONDS)
            }
            captured.add(capture)
        }

        listOf(captureWhileTheOtherDoes(LOGGER_NAME), captureWhileTheOtherDoes(OTHER_LOGGER_NAME)).forEach { it.join() }

        val loggerNamesByCapture = captured.map { capture -> capture.entries.map(LogEntry::loggerName) }
        assertThat(loggerNamesByCapture.sortedBy { it.toString() }).containsExactly(listOf(LOGGER_NAME), listOf(OTHER_LOGGER_NAME))
    }

    @Test
    fun `capturing after something replaced the logging function`() {

        val factory = DefaultLoggerFactory(defaultLoggingFunction = {})
        withCapturedLogs(loggerName = LOGGER_NAME, factory = factory) {}
        val replacementOutput = ConcurrentLinkedQueue<LogEntry>()
        factory.configure { loggingFunction = Log(replacementOutput::add) }

        val (_, logs) = withCapturedLogs(loggerName = LOGGER_NAME, factory = factory) { factory.logger(LOGGER_NAME).info { "After the replacement" } }

        assertThat(logs).hasMessagesContaining("After the replacement")
        assertThat(replacementOutput.toList()).containsExactly(*logs.toTypedArray())
    }

    @Test
    fun `capturing the logs of an object whose class logs with its companion object`() {

        val component = SelfLoggingComponent()

        val (_, logs) = withCapturedLogsOf(component) { component.work() }

        assertThat(logs).hasMessagesContaining("Working")
    }

    private class SelfLoggingComponent {

        fun work() {

            logger.info { "Working" }
        }

        companion object : Loggable()
    }

    private companion object {
        const val LOGGER_NAME = "the logger"
        const val OTHER_LOGGER_NAME = "the other logger"
        const val RESULT = "the result"
        const val LONG_ENOUGH_SECONDS = 10L
    }
}
