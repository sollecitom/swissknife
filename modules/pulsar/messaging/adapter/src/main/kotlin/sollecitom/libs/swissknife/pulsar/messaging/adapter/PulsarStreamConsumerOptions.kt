package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientSettings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * How a Pulsar consumer behaves where its caller decides: how it waits before re-attempting a decode that must be retried, and how long its subscribe may be refused as busy
 * before it warns, [consumerHandOverLimit], which follows the broker's consumer session grace period. Services fill the limit from their client settings, with
 * [PulsarClientSettings.consumerOptions]. Refuses a limit that isn't positive. Equal when every option is.
 */
class PulsarStreamConsumerOptions(val decodeRetry: DecodeRetry = DecodeRetry(), val consumerHandOverLimit: Duration = PulsarClientConfiguration.defaultConsumerHandOverLimit) {

    init {
        require(consumerHandOverLimit.isPositive()) { "The consumer hand-over limit must be positive: $consumerHandOverLimit" }
    }

    override fun equals(other: Any?) = this === other || other is PulsarStreamConsumerOptions && decodeRetry == other.decodeRetry && consumerHandOverLimit == other.consumerHandOverLimit

    override fun hashCode() = 31 * decodeRetry.hashCode() + consumerHandOverLimit.hashCode()

    override fun toString() = "PulsarStreamConsumerOptions(decodeRetry: $decodeRetry, consumerHandOverLimit: $consumerHandOverLimit)"
}

/** Consumer options with these settings' consumer hand-over limit, and [decodeRetry]. */
fun PulsarClientSettings.consumerOptions(decodeRetry: DecodeRetry = DecodeRetry()): PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(decodeRetry = decodeRetry, consumerHandOverLimit = consumerHandOverLimit)

/**
 * How long `receive()` waits before re-attempting a decode that must be retried: [initialDelay] first, then doubling, up to [maximumDelay]. It never runs out, so a message that
 * can't be decoded yet waits in place for the fix, never escaping `receive()`. Refuses a delay that isn't positive, and a maximum below the initial delay. Equal when both delays are.
 */
class DecodeRetry(val initialDelay: Duration = 1.seconds, val maximumDelay: Duration = 1.minutes) {

    init {
        require(initialDelay.isPositive()) { "The initial delay must be positive: $initialDelay" }
        require(maximumDelay >= initialDelay) { "The maximum delay ($maximumDelay) can't be below the initial delay ($initialDelay)" }
    }

    /** The wait before the attempt after [failedAttempts] failed ones, the first of which waits [initialDelay]. */
    fun delayAfter(failedAttempts: Int): Duration {

        require(failedAttempts >= 1) { "A wait follows at least one failed attempt: $failedAttempts" }
        val doublings = (failedAttempts - 1).coerceAtMost(MAX_DOUBLINGS)
        return (initialDelay * (1L shl doublings).toDouble()).coerceAtMost(maximumDelay)
    }

    override fun equals(other: Any?) = this === other || other is DecodeRetry && initialDelay == other.initialDelay && maximumDelay == other.maximumDelay

    override fun hashCode() = 31 * initialDelay.hashCode() + maximumDelay.hashCode()

    override fun toString() = "DecodeRetry(initialDelay: $initialDelay, maximumDelay: $maximumDelay)"

    private companion object {
        // Beyond this many doublings any positive delay is past any sensible maximum, and the shift stays in range.
        const val MAX_DOUBLINGS = 40
    }
}
