package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isLessThan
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
    fun `describing an unsupported client whose cause carries outside text`() {

        val need = "report partition assignment changes (read a segment's key buckets)"
        val cause = IllegalStateException("segment descriptor from the broker\nforged line " + "x".repeat(2 * OutsideText.MAX_LENGTH))

        val unsupported = PulsarClientUnsupported(need, cause)

        val describedNeed = "$NEEDING_PREFIX$need: "
        val described = unsupported.message.orEmpty()
        val describedCause = described.removePrefix(describedNeed)
        val causeText = cause.toString()
        assertThat(described).startsWith(describedNeed)
        assertThat(described).doesNotContain("\n")
        assertThat(describedCause).contains("\\u000aforged line")
        assertThat(describedCause.length).isLessThan(causeText.length)
        assertThat(unsupported.cause).isSameInstanceAs(cause)
    }

    private companion object {
        // How the failure's message starts, before the need it names.
        const val NEEDING_PREFIX = "The Pulsar client in use doesn't let this adapter "
    }
}
