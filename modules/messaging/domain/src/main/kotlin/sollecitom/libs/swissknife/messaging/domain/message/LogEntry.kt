package sollecitom.libs.swissknife.messaging.domain.message

import sollecitom.libs.swissknife.core.domain.text.Name
import kotlin.time.Instant

/**
 * Where a log appended a received message: the [log] that counts it, its [index] in that log, and when the log appended it, [appendedAt], by the log's own clock.
 * An index is only comparable with indexes of the same log. Either [index] or [appendedAt] is null when the log records only the other.
 * Equal when all three are.
 */
class LogEntry private constructor(val log: Name, val index: Long?, val appendedAt: Instant?) {

    override fun equals(other: Any?) = this === other || other is LogEntry && log == other.log && index == other.index && appendedAt == other.appendedAt

    override fun hashCode() = 31 * (31 * log.hashCode() + index.hashCode()) + appendedAt.hashCode()

    override fun toString() = "LogEntry(log=${log.value}, index=$index, appendedAt=$appendedAt)"

    companion object {

        /** The entry of [log] at [index], appended at [appendedAt]. Refuses a negative index, and an entry with neither an index nor an append time. */
        fun of(log: Name, index: Long?, appendedAt: Instant?): LogEntry {

            require(index != null || appendedAt != null) { "A log entry has an index, an append time or both" }
            require(index == null || index >= 0) { "A log entry's index is never negative: $index" }
            return LogEntry(log, index, appendedAt)
        }
    }
}
