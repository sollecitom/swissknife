package sollecitom.libs.swissknife.logger.json.formatter

import sollecitom.libs.swissknife.logger.core.FormatLogEntry
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import org.json.JSONObject
import sollecitom.libs.swissknife.logger.core.defaults.asJsonObjectOrText
import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.kotlin.failure.policy.stackTraceText

object DefaultFormatToJson : FormatLogEntry<String> {

    override fun invoke(entry: LogEntry): String {

        val json = entry.toJson()
        return json.toString()
    }

    private fun LogEntry.toJson() = JSONObject().apply {
        put(Fields.message, message)
        put(Fields.logger, loggerName)
        put(Fields.level, level.name)
        put(Fields.timestamp, timestamp.toString())
        put(Fields.thread, threadName)
        put(Fields.contextMap, context.toJson())
        error?.let { put(Fields.error, it.toJson()) }
    }

    private fun LoggingContext.toJson(): JSONObject = asMap().entries.fold(JSONObject()) { json, entry -> json.put(entry.key, entry.value.asJsonObjectOrText()) }

    private fun Throwable.toJson(): JSONObject = JSONObject().apply {
        put(Fields.errorMessage, description())
        put(Fields.errorStackTrace, stackTraceText())
    }

    object Fields {

        const val message = "message"
        const val level = "level"
        const val timestamp = "timestamp"
        const val logger = "logger"
        const val thread = "thread"
        const val contextMap = "context"
        const val error = "error"
        const val errorMessage = "message"
        const val errorStackTrace = "stack-trace"
    }
}