package sollecitom.libs.swissknife.messaging.domain.text

import java.util.Locale

/**
 * Makes text that came from outside the process (a message key, a header, a failure's message) safe to log or show in a health detail: escaped, so it can't forge lines or
 * hide characters, and capped, so it can't flood the log.
 */
object OutsideText {

    const val MAX_LENGTH = 256

    /** [text] with backslashes and control or non-printing characters escaped as `\uXXXX`, cut to [MAX_LENGTH] characters with its full length stated. */
    fun forLogs(text: String): String {

        val escaped = StringBuilder()
        var consumed = 0
        while (consumed < text.length) {
            val next = text[consumed].escaped()
            if (escaped.length + next.length > MAX_LENGTH) break
            escaped.append(next)
            consumed++
        }
        return if (consumed == text.length) escaped.toString() else "$escaped… (${text.length} characters)"
    }

    private fun Char.escaped(): String = if (this == '\\' || isNonPrinting()) String.format(Locale.ROOT, "\\u%04x", code) else toString()

    private fun Char.isNonPrinting() = isISOControl() || isSurrogate() || Character.getType(this).toByte() in nonPrintingTypes

    private val nonPrintingTypes = setOf(Character.FORMAT, Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.PRIVATE_USE)
}
