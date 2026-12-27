package sollecitom.libs.swissknife.logging.standard.configuration

import assertk.assertThat
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.json.test.utils.compliesWith
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.logger.json.formatter.jsonSchema
import sollecitom.libs.swissknife.logging.standard.configuration.LogFormat.JSON
import sollecitom.libs.swissknife.logging.standard.configuration.LogFormat.PLAIN
import kotlin.time.Clock

/* Each test reads its configuration from an environment of its own, and checks the format it selected on an entry, so none changes the process-wide logging configuration, system properties or standard output. */
@TestInstance(PER_CLASS)
class StandardLoggingTests {

    @Test
    fun `selecting the JSON format option explicitly`() {

        val customizer = StandardLoggingConfiguration(environment = Environment.EMPTY, defaultLogFormat = JSON)

        val formatted = JSONObject(customizer.format(anEntry()))

        assertThat(formatted).compliesWith(LogEntry.jsonSchema)
    }

    @Test
    fun `selecting the JSON format option by using the log format setting`() {

        val environment = Environment.from(StandardLoggingConfiguration.logFormat.environmentName to "json")
        val customizer = StandardLoggingConfiguration(environment = environment, defaultLogFormat = PLAIN)

        val formatted = JSONObject(customizer.format(anEntry()))

        assertThat(formatted).compliesWith(LogEntry.jsonSchema)
    }

    private fun anEntry() = LogEntry(loggerName = "Some logger", message = "Hello world", threadName = Thread.currentThread().name, timestamp = Clock.System.now(), error = null, level = LoggingLevel.INFO, context = LoggingContext.Empty)
}
