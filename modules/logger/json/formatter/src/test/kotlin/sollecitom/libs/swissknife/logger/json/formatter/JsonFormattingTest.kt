package sollecitom.libs.swissknife.logger.json.formatter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import sollecitom.libs.swissknife.json.test.utils.compliesWith
import sollecitom.libs.swissknife.json.test.utils.containsSameEntriesAs
import sollecitom.libs.swissknife.json.utils.getRequiredJSONObject
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import sollecitom.libs.swissknife.logger.core.implementation.withEntries
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Clock

@TestInstance(PER_CLASS)
private class JsonFormattingTest {

    @Test
    fun `the produced JSON complies with the log entry schema`() = runBlocking {

        val loggerName = "my-logger"
        val message = "something urgent"
        val threadName = "whatever-thread-1"
        val timestamp = Clock.System.now()
        val error = IllegalStateException("Boom!", IllegalArgumentException("Ouch!"))
        val level = sollecitom.libs.swissknife.logger.core.LoggingLevel.WARN
        val context = LoggingContext.withEntries(mapOf("context-key-1" to "context-value-1", "context-key-2" to "context-value-2"))
        val entry = LogEntry(loggerName, message, threadName, timestamp, error, level, context)

        val entryAsString = DefaultFormatToJson(entry)
        val entryAsJsonObject = JSONObject(entryAsString)

        assertThat(entryAsJsonObject).compliesWith(LogEntry.jsonSchema)
    }

    @Test
    fun `an error without a message still complies with the log entry schema`() = runBlocking {

        val entry = LogEntry("my-logger", "something urgent", "whatever-thread-1", Clock.System.now(), IllegalStateException(), sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR, LoggingContext.withEntries(emptyMap()))

        val entryAsJsonObject = JSONObject(DefaultFormatToJson(entry))

        assertThat(entryAsJsonObject).compliesWith(LogEntry.jsonSchema)
    }

    @Test
    fun `an error whose text can't be read is still logged`() = runBlocking {

        val entry = LogEntry("my-logger", "something urgent", "whatever-thread-1", Clock.System.now(), UnreadableFailure(), sollecitom.libs.swissknife.logger.core.LoggingLevel.ERROR, LoggingContext.withEntries(emptyMap()))

        val entryAsJsonObject = JSONObject(DefaultFormatToJson(entry))

        assertThat(entryAsJsonObject).compliesWith(LogEntry.jsonSchema)
        assertThat(entryAsJsonObject.getRequiredJSONObject("error").getString("message")).isEqualTo(UnreadableFailure::class.java.name)
        assertThat(entryAsJsonObject.getRequiredJSONObject("error").getString("stack-trace")).contains(UnreadableFailure::class.java.name)
    }

    @Test
    fun `the context can contain JSON objects`() = runBlocking {

        val loggerName = "my-logger"
        val message = "something urgent"
        val threadName = "whatever-thread-1"
        val timestamp = Clock.System.now()
        val error = IllegalStateException("Boom!", IllegalArgumentException("Ouch!"))
        val level = sollecitom.libs.swissknife.logger.core.LoggingLevel.WARN
        val jsonContextValue = JSONObject().apply {
            put("key1", "value1")
            put("key2", JSONObject().apply {
                put("key3", "value3")
            })
        }
        val context = LoggingContext.withEntries(mapOf("string-key" to "context-value-1", "json-key" to jsonContextValue.toString()))
        val entry = LogEntry(loggerName, message, threadName, timestamp, error, level, context)

        val entryAsString = DefaultFormatToJson(entry)
        val entryAsJsonObject = JSONObject(entryAsString)

        val loggedContext = entryAsJsonObject.getRequiredJSONObject("context")
        val jsonKeyValue = loggedContext.getRequiredJSONObject("json-key")
        assertThat(jsonKeyValue).containsSameEntriesAs(jsonContextValue)
        assertThat(entryAsJsonObject).compliesWith(LogEntry.jsonSchema)
    }

    private class UnreadableFailure : RuntimeException() {

        override val message: String get() = error("can't read the message")

        override fun toString(): String = error("can't print")
    }
}
