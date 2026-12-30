package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.channels.ClosedReceiveChannelException
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionUnassigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.TopicPartition
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarClientUnsupported
import sollecitom.libs.swissknife.pulsar.messaging.internals.AssignmentWatch
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.SegmentHolder

/**
 * One topic's partitions, as this consumer reports them: each segment v5 assigns it is a partition. For each partition the events alternate, starting with [PartitionAssigned].
 *
 * A segment added to the set is assigned at once, and `receive()` assigns a message's segment before handing the message over if it isn't yet, so no message comes before its
 * partition's assignment. A segment removed from the set is released: marked with what v5 holds it with then, and unassigned once v5 has closed that and every message of it
 * handed over is acknowledged, checked after each change, after each acknowledgement and once a second. A segment assigned again while its release is in progress cancels the
 * release if v5 still reads it through the same consumer; otherwise it's unassigned when the old one closes, then assigned. A message of a segment already unassigned (a
 * straggler) assigns it again, and releases it again at once. When the consumer stops, every partition still held is unassigned. Each pass finishes releases first, then
 * removals, then additions.
 *
 * A segment held only in part, by key bucket, can't be reported as a partition held whole, so it fails the consumer, as does a watch that can't be read; nothing more is
 * reported after either, and no message is handed over, until the consumer stops and every partition still held is unassigned. Once the consumer stopped, nothing is handed over
 * either: [handingOver] decides under the same lock [stopped] takes, so a message is handed over before its partition's [PartitionUnassigned], never after.
 *
 * Thread-safe: v5's threads report changes while `receive()` and acknowledgements run on the caller's. Each step gathers its events under the lock and emits them after
 * releasing it, in the order the steps ran, before the step returns; the consumer is failed outside the lock too. [emit] runs one event at a time, so it mustn't wait for
 * another thread's step that emits.
 */
internal class PartitionAssignments(private val topic: Topic, private val consumerName: String, private val emit: (PartitionAssignmentChange) -> Unit, private val fail: (RuntimeException) -> Unit) {

    private val lock = Any()
    private val emitting = Any()
    private val pending = ArrayDeque<PartitionAssignmentChange>()
    private val partitions = HashMap<Long, Held>()
    private val lastHandedOver = HashMap<Long, Long>()
    private var assigned: Set<Long> = emptySet()
    private var lastAcknowledged = 0L
    private var watch: AssignmentWatch? = null
    private var failure: RuntimeException? = null
    private var stopped = false

    /** Starts reporting from [watch], installed on a newly subscribed consumer: what it holds now is read at once, so a change between subscribing and installing isn't missed. */
    fun watching(watch: AssignmentWatch) {
        reporting {
            this.watch = watch
            reconcile(watch)
        }
    }

    /** v5 recorded a new assignment: reads it and reports what changed. */
    fun changed() {
        reporting { watch?.let(::reconcile) }
    }

    /**
     * `receive()` is about to hand over the message at [sequence] of [segment]: its partition is assigned first if it isn't yet. Throws when it mustn't be handed over: the
     * failure that broke the reporting, or [ClosedReceiveChannelException] once the consumer stopped.
     */
    fun handingOver(segment: Long, sequence: Long) {
        val handed = reporting {
            lastHandedOver[segment] = maxOf(lastHandedOver[segment] ?: 0L, sequence)
            if (segment !in partitions) {
                assign(segment)
                if (segment !in assigned) release(segment, watch?.holder(segment)?.orBroken("find what holds a segment it no longer holds"))
            }
        }
        if (!handed) throw synchronized(lock) { failure } ?: ClosedReceiveChannelException("Pulsar consumer '$consumerName' was stopped")
    }

    /** The caller acknowledged everything up to [sequence]: releases waiting on it may finish. */
    fun acknowledged(sequence: Long) {
        reporting {
            lastAcknowledged = maxOf(lastAcknowledged, sequence)
            finishReleases()
        }
    }

    /** The periodic check: releases waiting on v5 may finish. */
    fun check() {
        reporting { finishReleases() }
    }

    /** The consumer stopped: every partition still held is unassigned, even after the reporting broke, and nothing is reported or handed over after. */
    fun stopped() {
        val gathered = synchronized(lock) {
            if (stopped) return
            stopped = true
            partitions.keys.sorted().forEach(::unassign)
            partitions.clear()
            pending.isNotEmpty()
        }
        if (gathered) emitPending()
    }

    private fun reconcile(watch: AssignmentWatch) {

        val segments = watch.current().orBroken("read the segments it holds")
        segments.firstOrNull { !it.whole }?.let { throw ReportingBroken(partial(it.id)) }
        val now = segments.map { it.id }.toSet()
        finishReleases()
        partitions.filter { (segment, held) -> held == Held.Whole && segment !in now }.keys.sorted().forEach { removed -> release(removed, watch.holder(removed).orBroken("find what holds a segment it's releasing")) }
        partitions.filter { (segment, held) -> held is Held.Releasing && held.assignedAgain && segment !in now }.forEach { (segment, held) -> partitions[segment] = (held as Held.Releasing).copy(assignedAgain = false) }
        now.sorted().forEach { added -> added(added, watch) }
        assigned = now
        finishReleases()
    }

    private fun added(segment: Long, watch: AssignmentWatch) {

        when (val held = partitions[segment]) {
            null -> assign(segment)
            Held.Whole -> Unit
            is Held.Releasing -> {
                val stillReading = held.holder?.let { watch.stillReading(it).orBroken("tell a cancelled release from a finished one") } ?: false
                partitions[segment] = if (stillReading) Held.Whole else held.copy(assignedAgain = true)
            }
        }
    }

    private fun release(segment: Long, holder: SegmentHolder?) {
        partitions[segment] = Held.Releasing(holder, assignedAgain = false)
        finishRelease(segment)
    }

    private fun finishReleases() = partitions.filterValues { it is Held.Releasing }.keys.sorted().forEach(::finishRelease)

    // Released once v5 has closed what held the segment, which it does only once everything it delivered from it is acknowledged, and every message of it handed over is.
    private fun finishRelease(segment: Long) {

        val releasing = partitions[segment] as? Held.Releasing ?: return
        if ((lastHandedOver[segment] ?: 0L) > lastAcknowledged) return
        val closed = releasing.holder?.let { holder -> watch?.released(holder)?.orBroken("tell when v5 has let a segment go") ?: true } ?: true
        if (!closed) return
        unassign(segment)
        if (releasing.assignedAgain) {
            assign(segment)
        } else {
            partitions.remove(segment)
            lastHandedOver.remove(segment)
        }
    }

    private fun assign(segment: Long) {
        partitions[segment] = Held.Whole
        pending.addLast(PartitionAssigned(topicPartition(segment), consumerName))
    }

    private fun unassign(segment: Long) = pending.addLast(PartitionUnassigned(topicPartition(segment), consumerName))

    private fun topicPartition(segment: Long) = TopicPartition(topic, Topic.Partition.of(segment))

    private fun partial(segment: Long) = IllegalStateException(
        "Pulsar consumer '$consumerName' holds only some of the key buckets of segment $segment of topic ${topic.fullName.value}, so it can't report the segment as a partition " +
            "it holds whole: the broker must run with scalableTopicEntryBucketBudget=1 and scalableTopicEntryBucketMaxPerSegment=1, set before the topic was created",
    )

    // Runs [step] under the lock, unless the reporting is over; false when it is, or [step] broke it. The events it gathers are emitted once the lock is released. A failure it
    // meets ends the reporting, keeping what it gathered before failing, and fails the consumer once the lock is released, so closing never runs inside the lock v5 reports
    // through.
    private inline fun reporting(step: () -> Unit): Boolean {

        var broke: RuntimeException? = null
        var gathered = false
        val ran = synchronized(lock) {
            if (failure != null || stopped) return@synchronized false
            val before = pending.size
            try {
                step()
            } catch (refused: ReportingBroken) {
                failure = refused.failure
                broke = refused.failure
            }
            gathered = pending.size > before
            true
        }
        if (gathered) emitPending()
        broke?.let(fail)
        return ran && broke == null
    }

    // Emits every gathered event, in the order the steps gathered them, outside the lock. One thread emits at a time, so the order holds; a step that gathered events waits
    // here, and finds them already emitted or emits them, so they're out before it returns. A step that gathered none doesn't wait.
    private fun emitPending() = synchronized(emitting) {
        while (true) {
            val next = synchronized(lock) { pending.removeFirstOrNull() } ?: break
            emit(next)
        }
    }

    private fun <VALUE> Reached<VALUE>.orBroken(need: String): VALUE = when (this) {
        is Reached.Applied -> value
        is Reached.Refused -> throw ReportingBroken(PulsarClientUnsupported("report partition assignment changes ($need)", cause))
    }

    /* Ends a reporting step that met a failure, carrying it out of the lock. Never leaves this class. */
    private class ReportingBroken(val failure: RuntimeException) : RuntimeException(failure.message, failure, false, false)

    private sealed interface Held {

        /** Held whole, and reported as assigned. */
        data object Whole : Held

        /** Leaving: [holder] is what v5 held it with when it left, null when v5 held nothing; [assignedAgain] when it came back while leaving. */
        data class Releasing(val holder: SegmentHolder?, val assignedAgain: Boolean) : Held
    }
}
