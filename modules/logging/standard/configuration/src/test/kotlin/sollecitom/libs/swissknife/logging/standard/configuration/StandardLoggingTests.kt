package sollecitom.libs.swissknife.logging.standard.configuration

import assertk.assertThat
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.json.test.utils.compliesWith
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.logger.json.formatter.jsonSchema
import sollecitom.libs.swissknife.logging.standard.configuration.LogFormat.JSON
import sollecitom.libs.swissknife.logging.standard.configuration.LogFormat.PLAIN
import sollecitom.libs.swissknife.logging.standard.configuration.StandardLoggingConfiguration.Properties.FORMAT_ENV_VARIABLE
import sollecitom.libs.swissknife.logging.standard.configuration.StandardLoggingConfiguration.Properties.FORMAT_JSON
import kotlin.time.Clock

/* Each test reads its configuration from a map of its own, and checks the format it selected on an entry, so none changes the process-wide logging configuration, system properties or standard output. */
@TestInstance(PER_CLASS)
class StandardLoggingTests {

    @Test
    fun `selecting the JSON format option explicitly`() {

        val customizer = StandardLoggingConfiguration(defaultLogFormat = JSON, readConfigurationValue = emptyMap<String, String>()::get)

        val formatted = JSONObject(customizer.format(anEntry()))

        assertThat(formatted).compliesWith(LogEntry.jsonSchema)
    }

    @Test
    fun `selecting the JSON format option by using the default log format property name`() {

        val configuration = mapOf(FORMAT_ENV_VARIABLE to FORMAT_JSON)
        val customizer = StandardLoggingConfiguration(defaultLogFormat = PLAIN, readConfigurationValue = configuration::get)

        val formatted = JSONObject(customizer.format(anEntry()))

        assertThat(formatted).compliesWith(LogEntry.jsonSchema)
    }

    @Test
    fun `selecting the JSON format option by using a custom log format property name`() {

        val configuration = mapOf(CUSTOM_LOG_FORMAT_PROPERTY_NAME to FORMAT_JSON)
        val customizer = StandardLoggingConfiguration(defaultLogFormat = PLAIN, logFormatEnvironmentVariableName = CUSTOM_LOG_FORMAT_PROPERTY_NAME, readConfigurationValue = configuration::get)

        val formatted = JSONObject(customizer.format(anEntry()))

        assertThat(formatted).compliesWith(LogEntry.jsonSchema)
    }

    private fun anEntry() = LogEntry(loggerName = "Some logger", message = "Hello world", threadName = Thread.currentThread().name, timestamp = Clock.System.now(), error = null, level = LoggingLevel.INFO, context = LoggingContext.Empty)

    private companion object {
        const val CUSTOM_LOG_FORMAT_PROPERTY_NAME = "CUSTOM_LOG_FORMAT_PROPERTY_NAME"
    }
}
