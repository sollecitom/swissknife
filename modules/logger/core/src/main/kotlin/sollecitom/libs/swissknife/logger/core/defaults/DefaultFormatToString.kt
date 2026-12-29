package sollecitom.libs.swissknife.logger.core.defaults

import sollecitom.libs.swissknife.logger.core.FormatLogEntry
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import org.json.JSONObject

object DefaultFormatToString : FormatLogEntry<String> {

    private val longestLoggingLevelNameLength = sollecitom.libs.swissknife.logger.core.LoggingLevel.entries.maxByOrNull { it.name.length }!!.name.length

    override fun invoke(entry: LogEntry): String {
        val errorStackTrace = entry.error?.stackTraceToString()
        return "[${entry.level.formatted()}] ${entry.timestamp} (${entry.threadName}) - ${entry.loggerName}: ${entry.message.withinOneEntry()} ${entry.context.formatted()}${errorStackTrace?.let { "\n${it.prependIndent()}" } ?: ""}"
    }

    // A message can carry untrusted text: later lines are indented so none can pass for a new entry, and control characters that rewrite a terminal or a line are escaped.
    private fun String.withinOneEntry(): String = replace(rewritingCharacters) { "\\u%04x".format(it.value[0].code) }.replace("\n", "\n    ")

    private val rewritingCharacters = Regex("[\\p{Cntrl}&&[^\\n\\t]]|\u2028|\u2029")

    private fun LoggingContext.formatted(): String {

        val json = JSONObject()
        forEach { (key, value) ->
            json.put(key, value.asJsonObjectOrText())
        }
        return "- context: $json"
    }

    private fun sollecitom.libs.swissknife.logger.core.LoggingLevel.formatted() = name.padEnd(length = longestLoggingLevelNameLength)
}
