package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientSettings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * How a Pulsar consumer behaves where its caller decides: how it waits before re-attempting a decode that must be retried; how long its subscribe may be refused as busy
 * before it warns, [consumerHandOverLimit], which follows the broker's consumer session grace period; and how many messages each segment prefetches, [receiveQueueSize].
 * Services fill the limit from their client settings, with [PulsarClientSettings.consumerOptions]. Refuses a limit that isn't positive and a queue below one message. Equal
 * when every option is.
 *
 * The queue bounds what a consumer holds: a topic consumer holding S segments holds up to ((Q + 2)·S + Q + S + 2 + E)·B, with B the largest message it accepts and E how much
 * decoding expands a value: (Q + 2)·B per segment, then v5's buffer and the message in hand for the topic. B is the larger of the client's message size limit L and the
 * broker's `maxMessageSize`, as a consumer accepts any producer's message up to the broker's limit: a smaller L bounds only what the client's own producers write. Its default, [DEFAULT_RECEIVE_QUEUE_SIZE], is Pulsar's own, which the
 * v4 adapter ran with, so throughput and memory exposure match it. An ordered consumer's segment moving to another consumer, or splitting, waits until its old owner has
 * processed what it had prefetched, up to about Q messages when it's behind and few when it keeps up, so a service with a slow handler lowers Q to shorten the wait, and
 * raises [consumerHandOverLimit] above Q times the handler's time to keep an expected wait from warning. A smaller queue holds less and waits less but costs throughput (a
 * queue of 10 kept 1% to 3% of the default's throughput with 1 ms to 5 ms of network latency); a smaller L lowers the exposure without that cost only where the broker refuses
 * larger messages on the topic, or every producer writing to it uses that L.
 */
class PulsarStreamConsumerOptions(val decodeRetry: DecodeRetry = DecodeRetry(), val consumerHandOverLimit: Duration = PulsarClientConfiguration.defaultConsumerHandOverLimit, val receiveQueueSize: Int = DEFAULT_RECEIVE_QUEUE_SIZE) {

    init {
        require(consumerHandOverLimit.isPositive()) { "The consumer hand-over limit must be positive: $consumerHandOverLimit" }
        require(receiveQueueSize >= 1) { "A receive queue holds at least one message: $receiveQueueSize" }
    }

    override fun equals(other: Any?) = this === other || other is PulsarStreamConsumerOptions && decodeRetry == other.decodeRetry && consumerHandOverLimit == other.consumerHandOverLimit && receiveQueueSize == other.receiveQueueSize

    override fun hashCode() = 31 * (31 * decodeRetry.hashCode() + consumerHandOverLimit.hashCode()) + receiveQueueSize

    override fun toString() = "PulsarStreamConsumerOptions(decodeRetry: $decodeRetry, consumerHandOverLimit: $consumerHandOverLimit, receiveQueueSize: $receiveQueueSize)"

    companion object {
        /** Pulsar's own receive queue, the one the v4 adapter ran with. */
        const val DEFAULT_RECEIVE_QUEUE_SIZE = 1_000
    }
}

/** Consumer options with these settings' consumer hand-over limit, [decodeRetry] and [receiveQueueSize]. */
fun PulsarClientSettings.consumerOptions(decodeRetry: DecodeRetry = DecodeRetry(), receiveQueueSize: Int = PulsarStreamConsumerOptions.DEFAULT_RECEIVE_QUEUE_SIZE): PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(decodeRetry = decodeRetry, consumerHandOverLimit = consumerHandOverLimit, receiveQueueSize = receiveQueueSize)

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
