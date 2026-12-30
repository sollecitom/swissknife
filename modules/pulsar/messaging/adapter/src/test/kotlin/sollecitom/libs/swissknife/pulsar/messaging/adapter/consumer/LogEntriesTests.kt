package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.LogEntry
import sollecitom.libs.swissknife.pulsar.messaging.internals.BrokerEntry
import kotlin.time.Instant

@TestInstance(PER_CLASS)
class LogEntriesTests {

    @Test
    fun `a broker's stamp becomes the message's log entry`() {

        val entry = LogEntries().logEntryOf(BrokerEntry(log = LOG, index = 7, appendedAtEpochMillis = 1_000))

        assertThat(entry).isEqualTo(LogEntry.of(log = Name(LOG), index = 7, appendedAt = Instant.fromEpochMilliseconds(1_000)))
    }

    // Pulsar reads the index as a signed long, so a stamp of 2^63 or more arrives negative, which a log entry refuses.
    @Test
    fun `a stamp a log entry refuses gives no log entry, and the message is processed as usual`() {

        val entry = LogEntries().logEntryOf(BrokerEntry(log = LOG, index = Long.MIN_VALUE, appendedAtEpochMillis = null))

        assertThat(entry).isNull()
    }

    private companion object {
        const val LOG = "segment://tenant/namespace/orders/0"
    }
}
