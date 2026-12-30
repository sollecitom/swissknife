package sollecitom.libs.swissknife.pulsar.test.utils

import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.impl.ConsumerBase
import java.util.concurrent.CompletableFuture

/**
 * The receive queue of each segment consumer this Stream consumer reads through, by segment: the most messages each prefetches, from the configuration it was made with. Read
 * from v5's private `segmentConsumers` map, so tests can check the bound the adapter sets. Waits for segment consumers still subscribing.
 */
fun StreamConsumer<*>.segmentReceiveQueues(): Map<Long, Int> {
    val segmentConsumers = javaClass.getDeclaredField(SEGMENT_CONSUMERS_FIELD).apply { isAccessible = true }.get(this) as Map<*, *>
    return segmentConsumers.entries.associate { (segment, consumer) -> segment as Long to ((consumer as CompletableFuture<*>).join() as ConsumerBase<*>).conf.receiverQueueSize }
}

private const val SEGMENT_CONSUMERS_FIELD = "segmentConsumers"
