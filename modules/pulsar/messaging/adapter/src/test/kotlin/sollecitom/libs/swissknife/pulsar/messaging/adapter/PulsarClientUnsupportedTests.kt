package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isTrue
import assertk.assertions.isSameInstanceAs
import assertk.assertions.startsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.OutsideText

/* What a consumer closing on an unsupported client shows in readiness and the log: the need in full, and the cause's text, which can come from outside, escaped and capped. */
@TestInstance(PER_CLASS)
class PulsarClientUnsupportedTests {

    @Test
    fun `the message keeps the need whole and escapes and caps the cause's text`() {

        val need = "report partition assignment changes (read a segment's key buckets)"
        val cause = IllegalStateException("segment descriptor from the broker\nforged line " + "x".repeat(2 * OutsideText.MAX_LENGTH))

        val unsupported = PulsarClientUnsupported(need, cause)

        val prefix = "The Pulsar client in use doesn't let this adapter $need: "
        val message = unsupported.message.orEmpty()
        assertThat(message).startsWith(prefix)
        assertThat(message).doesNotContain("\n")
        assertThat(message).contains("\\u000aforged line")
        assertThat(message.removePrefix(prefix).length < cause.toString().length).isTrue()
        assertThat(unsupported.cause).isSameInstanceAs(cause)
    }
}
