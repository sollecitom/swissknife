package sollecitom.libs.swissknife.pulsar.messaging.internals

import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.impl.ConsumerBase
import org.apache.pulsar.client.impl.conf.ConsumerConfigurationData
import org.apache.pulsar.client.impl.v5.V5Interop
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.CompletableFuture
import org.apache.pulsar.client.api.MessageId as V4MessageId

/**
 * Bounds the receive queue of every segment consumer this builder will make to [size] messages, and v5's own buffer with it, through the builder's configuration (the private
 * `conf` of `StreamConsumerBuilderV5`), which `StreamConsumerBuilder` has no setting for. Every segment consumer clones that configuration. The size is read back from the same
 * configuration object, so [Reached.Applied] means it holds. Refused for a builder of another class, naming what's missing.
 */
fun StreamConsumerBuilder<*>.boundReceiveQueue(size: Int): Reached<Unit> = reaching {
    val configuration = javaClass.getDeclaredField(BUILDER_CONFIGURATION_FIELD).apply { isAccessible = true }.get(this) as ConsumerConfigurationData<*>
    configuration.receiverQueueSize = size
    check(configuration.receiverQueueSize == size) { "The receive queue reads back as ${configuration.receiverQueueSize}, not $size" }
}

/**
 * Where a received message sits, with the live position Pulsar acknowledges it by. [position] is read from the message's v5 ID; the live position is v4's, the type v5's
 * acknowledgement vector holds, and only this module touches it.
 */
class ConsumedPosition internal constructor(val position: SegmentPosition, internal val live: V4MessageId) {

    val segment: Long get() = position.segment

    override fun toString() = "ConsumedPosition($position)"
}

/** Where this received message sits, and its live position. Refused when either can't be read: Pulsar's layout changed, and the consumer fails closed. */
fun Message<*>.consumedPosition(): Reached<ConsumedPosition> = reaching {
    val position = id().toByteArray().framedSegmentPosition()
    val live = V5Interop.v4Message(this).orElseThrow { IllegalStateException("A received v5 message has no v4 message inside") }.messageId
    ConsumedPosition(position, live)
}

/**
 * Acknowledges, on a Stream consumer, everything up to each segment's position in a vector this adapter built itself from the messages it consumed, through v5's package-private
 * `ScalableStreamConsumer.ackUpToVector(Map)`, the path v5's own cumulative acknowledgement takes, release bookkeeping included. v5's own vector on a message can name a message
 * of another segment that is still queued, so it's never used.
 */
class VectorAcknowledgement private constructor(private val method: Method) {

    /** Acknowledges everything up to [vector] on [consumer]. What the acknowledgement itself throws is thrown as it is: only resolving the method is the internals' concern. */
    fun acknowledge(consumer: StreamConsumer<*>, vector: Collection<ConsumedPosition>) {

        val positions: Map<Long, V4MessageId> = vector.associate { it.segment to it.live }
        try {
            method.invoke(consumer, positions)
        } catch (failure: InvocationTargetException) {
            throw failure.targetException
        }
    }

    /** Whether [consumer] is of the class whose acknowledgement path was resolved: a subscribe that gave another kind of Stream consumer can't be acknowledged this way. */
    fun accepts(consumer: StreamConsumer<*>): Boolean = method.declaringClass.isInstance(consumer)

    companion object {

        /** Resolves the acknowledgement path once, before any subscribe attempt, so a Pulsar build without it fails the consumer's start. */
        fun resolve(): Reached<VectorAcknowledgement> = reaching {
            val consumerClass = Class.forName(STREAM_CONSUMER_CLASS)
            VectorAcknowledgement(consumerClass.getDeclaredMethod(ACK_UP_TO_VECTOR, Map::class.java).apply { isAccessible = true })
        }
    }
}

/**
 * The receive queue of each segment consumer this Stream consumer reads through, by segment: the most messages each prefetches, from the configuration it was made with. For
 * tests and diagnostics of the bound [boundReceiveQueue] sets. Waits for segment consumers still subscribing.
 */
fun StreamConsumer<*>.segmentReceiveQueues(): Reached<Map<Long, Int>> = reaching {
    val segmentConsumers = javaClass.getDeclaredField(SEGMENT_CONSUMERS_FIELD).apply { isAccessible = true }.get(this) as Map<*, *>
    segmentConsumers.entries.associate { (segment, consumer) -> segment as Long to ((consumer as CompletableFuture<*>).join() as ConsumerBase<*>).conf.receiverQueueSize }
}

/** What the broker stamped on an entry (PIP-70): the [log] it counts in, the segment topic, its [index] there, and when the log appended it, in epoch milliseconds. */
class BrokerEntry(val log: String, val index: Long?, val appendedAtEpochMillis: Long?)

/**
 * The broker-entry metadata of this received message, or null when the broker stamps none. v5's message doesn't expose it, so it's read from the v4 message inside
 * (`V5Interop.v4Message`, which Pulsar marks private). Refused when that route doesn't work; the caller treats that as observability lost, never as a failed message.
 */
fun Message<*>.brokerEntry(): Reached<BrokerEntry?> = reaching {
    val v4 = V5Interop.v4Message(this).orElseThrow { IllegalStateException("A received v5 message has no v4 message inside") }
    val index = v4.index.orElse(null)
    val appendedAt = v4.brokerPublishTime.orElse(null)
    if (index == null && appendedAt == null) null else BrokerEntry(log = v4.topicName, index = index, appendedAtEpochMillis = appendedAt)
}

/** The Pulsar version this module was built against; the no-broker contract test asserts the one on the runtime classpath is the same. */
const val BUILT_AGAINST_PULSAR_VERSION = "5.0.2"

/** The Pulsar version on the runtime classpath. */
fun runtimePulsarVersion(): Reached<String> = reaching { org.apache.pulsar.PulsarVersion.getVersion() }

private const val BUILDER_CONFIGURATION_FIELD = "conf"
private const val SEGMENT_CONSUMERS_FIELD = "segmentConsumers"
private const val STREAM_CONSUMER_CLASS = "org.apache.pulsar.client.impl.v5.ScalableStreamConsumer"
private const val ACK_UP_TO_VECTOR = "ackUpToVector"
