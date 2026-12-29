package sollecitom.libs.swissknife.logger.core.defaults

import sollecitom.libs.swissknife.logger.core.FormatLogEntry
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import org.json.JSONObject
import sollecitom.libs.swissknife.kotlin.failure.policy.stackTraceText

object DefaultFormatToString : FormatLogEntry<String> {

    private val longestLoggingLevelNameLength = sollecitom.libs.swissknife.logger.core.LoggingLevel.entries.maxByOrNull { it.name.length }!!.name.length

    override fun invoke(entry: LogEntry): String {
        val errorStackTrace = entry.error?.stackTraceText()?.withUnixLineEndings()
        return "[${entry.level.formatted()}] ${entry.timestamp} (${entry.threadName.onOneLine()}) - ${entry.loggerName.onOneLine()}: ${entry.message.withinOneEntry()} ${entry.context.formatted()}${errorStackTrace?.let { "\n${it.escaped().prependIndent()}" } ?: ""}"
    }

    // A message can carry untrusted text: later lines are indented so none can pass for a new entry, and characters that rewrite a terminal or a line are escaped first.
    private fun String.withinOneEntry(): String = escaped().replace("\n", "\n    ")

    // A stack trace ends its lines with the platform's separator; on a CRLF platform the carriage returns are line endings, not content to escape.
    private fun String.withUnixLineEndings(): String = replace("\r\n", "\n")

    // A field that stays on the entry's first line, such as the thread's name, escapes line breaks and tabs too.
    private fun String.onOneLine(): String = escaped().replace("\n", "\\u000a").replace("\t", "\\u0009")

    // A failure's text can carry untrusted content too, such as what a parser refused, so it's escaped the same way.
    private fun String.escaped(): String = replace(rewritingCharacters) { "\\u%04x".format(it.value[0].code) }

    // Control characters (C0 and C1) other than a line break or a tab, the line and paragraph separators, the bidirectional marks, and the bidirectional overrides and isolates.
    private val rewritingCharacters = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u200E\\u200F\\u061C\\u202A-\\u202E\\u2066-\\u2069&&[^\\n\\t]]")

    private fun LoggingContext.formatted(): String {

        val json = JSONObject()
        forEach { (key, value) ->
            json.put(key, value.asJsonObjectOrText())
        }
        return "- context: $json"
    }

    private fun sollecitom.libs.swissknife.logger.core.LoggingLevel.formatted() = name.padEnd(length = longestLoggingLevelNameLength)
}
