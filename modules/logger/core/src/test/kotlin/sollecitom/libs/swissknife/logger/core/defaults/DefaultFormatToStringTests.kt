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
    fun `an ordinary message is unchanged`() {

        val formatted = DefaultFormatToString(entry(message = "Started on port 8080\twith 4 workers"))

        assertThat(formatted).contains(": Started on port 8080\twith 4 workers ")
    }

    private fun entry(message: String) = LogEntry(loggerName = "test", message = message, threadName = "main", timestamp = Instant.fromEpochSeconds(0), error = null, level = LoggingLevel.INFO, context = LoggingContext.Empty)
}
