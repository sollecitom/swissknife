package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import org.apache.pulsar.client.api.v5.Message
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.LogEntry
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.messaging.internals.BrokerEntry
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.brokerEntry
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Instant

/*
 * Reads the broker-entry metadata of received messages. It's observability, so it fails soft: if Pulsar's route to it stops working, every message's log entry is null, the
 * loss is logged once at error level and shown in the consumer's health detail, and messages are processed as usual. An entry the broker stamped with values a log entry
 * refuses, such as an index of 2^63 or more, which reads as negative, gives that message a null log entry, logged once at warning level.
 */
internal class LogEntries {

    private val lost = AtomicBoolean(false)
    private val refused = AtomicBoolean(false)

    fun of(message: Message<*>, health: ConsumerHealth): LogEntry? = when (val reached = message.brokerEntry()) {
        is Reached.Applied -> reached.value?.let(::logEntryOf)
        is Reached.Refused -> null.also {
            if (lost.compareAndSet(false, true)) {
                logger.error(reached.cause) { "Pulsar's broker-entry metadata can't be read from received messages, so their log entries are null" }
                health.logEntriesLost("log entries unavailable: Pulsar's broker-entry metadata can't be read (${reached.cause::class.java.name})")
            }
        }
    }

    internal fun logEntryOf(entry: BrokerEntry): LogEntry? = catchingFailures { LogEntry.of(log = Name(entry.log), index = entry.index, appendedAt = entry.appendedAtEpochMillis?.let(Instant::fromEpochMilliseconds)) }.getOrElse { failure ->
        null.also { if (refused.compareAndSet(false, true)) logger.warn(failure) { "A broker-entry stamp can't be a log entry, so that message's log entry is null; later ones are not logged" } }
    }

    private companion object : Loggable()
}
