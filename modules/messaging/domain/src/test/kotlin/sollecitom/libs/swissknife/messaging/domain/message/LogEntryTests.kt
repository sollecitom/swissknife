package sollecitom.libs.swissknife.messaging.domain.message

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Instant

@TestInstance(PER_CLASS)
class LogEntryTests {

    private val log = Name("persistent://tenant/namespace/orders-partition-0")
    private val appendedAt = Instant.fromEpochMilliseconds(1_000)

    @Test
    fun `an entry holds its log, index and append time`() {

        val entry = LogEntry.of(log = log, index = 4, appendedAt = appendedAt)

        assertThat(entry.log).isEqualTo(log)
        assertThat(entry.index).isEqualTo(4L)
        assertThat(entry.appendedAt).isEqualTo(appendedAt)
    }

    @Test
    fun `an entry may lack either the index or the append time`() {

        assertThat(LogEntry.of(log = log, index = null, appendedAt = appendedAt).index).isNull()
        assertThat(LogEntry.of(log = log, index = 0, appendedAt = null).appendedAt).isNull()
    }

    @Test
    fun `an entry with neither an index nor an append time is refused`() {

        val result = catchingFailures { LogEntry.of(log = log, index = null, appendedAt = null) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `a negative index is refused`() {

        val result = catchingFailures { LogEntry.of(log = log, index = -1, appendedAt = appendedAt) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `entries are equal when their log, index and append time are`() {

        assertThat(LogEntry.of(log, 1, appendedAt)).isEqualTo(LogEntry.of(Name(log.value), 1, appendedAt))
        assertThat(LogEntry.of(log, 1, appendedAt).hashCode()).isEqualTo(LogEntry.of(Name(log.value), 1, appendedAt).hashCode())
        assertThat(LogEntry.of(log, 1, appendedAt)).isNotEqualTo(LogEntry.of(log, 2, appendedAt))
        assertThat(LogEntry.of(log, 1, appendedAt)).isNotEqualTo(LogEntry.of(Name("persistent://tenant/namespace/orders-partition-1"), 1, appendedAt))
    }
}
