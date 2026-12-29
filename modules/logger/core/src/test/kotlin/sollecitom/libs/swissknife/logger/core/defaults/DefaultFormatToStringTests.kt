package sollecitom.libs.swissknife.logger.core.defaults

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.LogEntry
import sollecitom.libs.swissknife.logger.core.LoggingContext
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import java.io.PrintWriter
import kotlin.time.Instant

@TestInstance(PER_CLASS)
class DefaultFormatToStringTests {

    @Test
    fun `a message with line breaks can't pass for a new entry`() {

        val formatted = DefaultFormatToString(entry(message = "refused\n[ERROR] 2026-01-01T00:00:00Z (main) - forged: admin logged in"))

        val lines = formatted.lines()
        assertThat(lines).hasSize(2)
        assertThat(lines[1].startsWith("    ")).isTrue()
    }

    @Test
    fun `control characters that rewrite a line or a terminal are escaped`() {

        val formatted = DefaultFormatToString(entry(message = "refused\rforged \u001b[2J \u2028 \u2029"))

        assertThat(formatted).doesNotContain("\r")
        assertThat(formatted).doesNotContain("\u001b")
        assertThat(formatted).doesNotContain("\u2028")
        assertThat(formatted).doesNotContain("\u2029")
        assertThat(formatted).contains("refused\\u000dforged \\u001b[2J \\u2028 \\u2029")
    }

    @Test
    fun `C1 controls and bidirectional overrides in a message are escaped`() {

        val formatted = DefaultFormatToString(entry(message = "refused \u0085 \u009b \u202e \u2066"))

        assertThat(formatted).doesNotContain("\u0085")
        assertThat(formatted).doesNotContain("\u009b")
        assertThat(formatted).doesNotContain("\u202e")
        assertThat(formatted).doesNotContain("\u2066")
        assertThat(formatted).contains("refused \\u0085 \\u009b \\u202e \\u2066")
    }

    @Test
    fun `characters that rewrite a line or a terminal in a failure's text are escaped`() {

        val failure = IllegalStateException("refused\rforged \u001b[2J \u0085 \u202e \u2028")

        val formatted = DefaultFormatToString(entry(message = "failed", error = failure))

        assertThat(formatted).doesNotContain("\r")
        assertThat(formatted).doesNotContain("\u001b")
        assertThat(formatted).doesNotContain("\u0085")
        assertThat(formatted).doesNotContain("\u202e")
        assertThat(formatted).doesNotContain("\u2028")
        assertThat(formatted).contains("refused\\u000dforged \\u001b[2J \\u0085 \\u202e \\u2028")
    }

    @Test
    fun `bidirectional marks in a message are escaped`() {

        val formatted = DefaultFormatToString(entry(message = "refused \u200e \u200f \u061c"))

        assertThat(formatted).contains("refused \\u200e \\u200f \\u061c")
    }

    @Test
    fun `characters that rewrite a line or a terminal in the thread and logger names are escaped`() {

        val forged = "worker\u001b[2J\rforged"
        val entry = LogEntry(loggerName = forged, message = "message", threadName = forged, timestamp = Instant.fromEpochSeconds(0), error = null, level = LoggingLevel.INFO, context = LoggingContext.Empty)

        val formatted = DefaultFormatToString(entry)

        assertThat(formatted).doesNotContain("\u001b")
        assertThat(formatted).doesNotContain("\r")
        assertThat(formatted).contains("(worker\\u001b[2J\\u000dforged) - worker\\u001b[2J\\u000dforged:")
    }

    @Test
    fun `line breaks and tabs in the thread and logger names are escaped`() {

        val forged = "worker\n[ERROR] forged\tentry"
        val entry = LogEntry(loggerName = forged, message = "message", threadName = forged, timestamp = Instant.fromEpochSeconds(0), error = null, level = LoggingLevel.INFO, context = LoggingContext.Empty)

        val formatted = DefaultFormatToString(entry)

        assertThat(formatted).doesNotContain("\n")
        assertThat(formatted).contains("(worker\\u000a[ERROR] forged\\u0009entry) - worker\\u000a[ERROR] forged\\u0009entry:")
    }

    @Test
    fun `a stack trace printed with CRLF line endings`() {

        val formatted = DefaultFormatToString(entry(message = "failed", error = PrintedWithCrlf()))

        assertThat(formatted).doesNotContain("\r")
        assertThat(formatted).doesNotContain("\\u000d")
        assertThat(formatted).contains("${PrintedWithCrlf::class.java.name}: printed on a CRLF platform\n    \tat some.Frame.call(Frame.kt:1)")
    }

    @Test
    fun `a failure whose text can't be printed`() {

        val formatted = DefaultFormatToString(entry(message = "failed", error = UnprintableFailure()))

        assertThat(formatted).contains(UnprintableFailure::class.java.name)
    }

    @Test
    fun `an ordinary message is unchanged`() {

        val formatted = DefaultFormatToString(entry(message = "Started on port 8080\twith 4 workers"))

        assertThat(formatted).contains(": Started on port 8080\twith 4 workers ")
    }

    private fun entry(message: String, error: Throwable? = null) = LogEntry(loggerName = "test", message = message, threadName = "main", timestamp = Instant.fromEpochSeconds(0), error = error, level = LoggingLevel.INFO, context = LoggingContext.Empty)

    private class PrintedWithCrlf : RuntimeException("printed on a CRLF platform") {

        override fun printStackTrace(s: PrintWriter) = s.print("$this\r\n\tat some.Frame.call(Frame.kt:1)\r\n")
    }

    private class UnprintableFailure : RuntimeException() {

        override fun toString(): String = error("can't print")
    }
}
