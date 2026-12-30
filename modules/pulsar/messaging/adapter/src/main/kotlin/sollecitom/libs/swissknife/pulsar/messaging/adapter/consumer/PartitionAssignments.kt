package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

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
 * A segment held only in part, by key bucket, can't be reported as a partition held whole, so it fails the consumer, as does a watch that can't be read; nothing is reported
 * after either. Thread-safe: v5's threads report changes while `receive()` and acknowledgements run on the caller's, and the consumer is failed outside the lock.
 */
internal class PartitionAssignments(private val topic: Topic, private val consumerName: String, private val emit: (PartitionAssignmentChange) -> Unit, private val fail: (RuntimeException) -> Unit) {

    private val lock = Any()
    private val partitions = HashMap<Long, Held>()
    private val lastHandedOver = HashMap<Long, Long>()
    private var assigned: Set<Long> = emptySet()
    private var lastAcknowledged = 0L
    private var watch: AssignmentWatch? = null
    private var over = false

    /** Starts reporting from [watch], installed on a newly subscribed consumer: what it holds now is read at once, so a change between subscribing and installing isn't missed. */
    fun watching(watch: AssignmentWatch) = reporting {
        this.watch = watch
        reconcile(watch)
    }

    /** v5 recorded a new assignment: reads it and reports what changed. */
    fun changed() = reporting { watch?.let(::reconcile) }

    /** `receive()` is about to hand over the message at [sequence] of [segment]: its partition is assigned first if it isn't yet. */
    fun handingOver(segment: Long, sequence: Long) = reporting {
        lastHandedOver[segment] = maxOf(lastHandedOver[segment] ?: 0L, sequence)
        if (segment !in partitions) {
            assign(segment)
            if (segment !in assigned) release(segment, watch?.holder(segment)?.orBroken("find what holds a segment it no longer holds"))
        }
    }

    /** The caller acknowledged everything up to [sequence]: releases waiting on it may finish. */
    fun acknowledged(sequence: Long) = reporting {
        lastAcknowledged = maxOf(lastAcknowledged, sequence)
        finishReleases()
    }

    /** The periodic check: releases waiting on v5 may finish. */
    fun check() = reporting { finishReleases() }

    /** The consumer stopped: every partition still held is unassigned, and nothing is reported after. */
    fun stopped() = synchronized(lock) {
        if (!over) {
            over = true
            partitions.keys.sorted().forEach(::unassign)
            partitions.clear()
        }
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
        emit(PartitionAssigned(topicPartition(segment), consumerName))
    }

    private fun unassign(segment: Long) = emit(PartitionUnassigned(topicPartition(segment), consumerName))

    private fun topicPartition(segment: Long) = TopicPartition(topic, Topic.Partition.of(segment))

    private fun partial(segment: Long) = IllegalStateException(
        "Pulsar consumer '$consumerName' holds only some of the key buckets of segment $segment of topic ${topic.fullName.value}, so it can't report the segment as a partition " +
            "it holds whole: the broker must run with scalableTopicEntryBucketBudget=1 and scalableTopicEntryBucketMaxPerSegment=1, set before the topic was created",
    )

    // Runs [step] under the lock. A failure it meets ends the reporting, and fails the consumer once the lock is released, so closing never runs inside the lock v5 reports through.
    private inline fun reporting(step: () -> Unit) {

        val failure = synchronized(lock) {
            if (over) return
            try {
                step()
                null
            } catch (broken: ReportingBroken) {
                over = true
                broken.failure
            }
        }
        failure?.let(fail)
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
