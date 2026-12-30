package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import org.apache.pulsar.client.api.v5.Message
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.LogEntry
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.brokerEntry
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Instant

/*
 * Reads the broker-entry metadata of received messages. It's observability, so it fails soft: if Pulsar's route to it stops working, every message's log entry is null, the
 * loss is logged once at error level and shown in the consumer's health detail, and messages are processed as usual.
 */
internal class LogEntries {

    private val lost = AtomicBoolean(false)

    fun of(message: Message<*>, health: ConsumerHealth): LogEntry? = when (val reached = message.brokerEntry()) {
        is Reached.Applied -> reached.value?.let { entry -> LogEntry.of(log = Name(entry.log), index = entry.index, appendedAt = entry.appendedAtEpochMillis?.let(Instant::fromEpochMilliseconds)) }
        is Reached.Refused -> null.also {
            if (lost.compareAndSet(false, true)) {
                logger.error(reached.cause) { "Pulsar's broker-entry metadata can't be read from received messages, so their log entries are null" }
                health.logEntriesLost("log entries unavailable: Pulsar's broker-entry metadata can't be read (${reached.cause::class.java.name})")
            }
        }
    }

    private companion object : Loggable()
}
