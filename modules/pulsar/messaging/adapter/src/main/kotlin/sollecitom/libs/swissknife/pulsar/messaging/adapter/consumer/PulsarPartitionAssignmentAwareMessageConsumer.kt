package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwarePartitionAssignmentAwareMessageConsumer

/*
 * The ordered consumer, made by [create] with the function it reports partition changes through, and the flow those changes are emitted on. The flow has no replay, so callers
 * collect it before start(); its buffer is unbounded, so emitting never blocks the threads that report, and a slow collector holds every event it hasn't collected yet. Events
 * are few, one per segment move, so the buffer stays small unless nobody collects.
 */
internal class PulsarPartitionAssignmentAwareMessageConsumer<VALUE> private constructor(private val consumer: ReadinessAwareMessageConsumer<VALUE>, private val changes: MutableSharedFlow<PartitionAssignmentChange>) : ReadinessAwarePartitionAssignmentAwareMessageConsumer<VALUE>, ReadinessAwareMessageConsumer<VALUE> by consumer {

    override val partitionAssignmentChanges: SharedFlow<PartitionAssignmentChange> = changes.asSharedFlow()

    companion object : Loggable() {

        fun <VALUE> of(create: (report: (PartitionAssignmentChange) -> Unit) -> ReadinessAwareMessageConsumer<VALUE>): ReadinessAwarePartitionAssignmentAwareMessageConsumer<VALUE> {

            val changes = MutableSharedFlow<PartitionAssignmentChange>(extraBufferCapacity = Int.MAX_VALUE)
            val consumer = create { change ->
                logger.debug { "Partition ${change.topicPartition.partition.id} of topic ${change.topicPartition.topic.fullName.value} was ${if (change is PartitionAssigned) "assigned to" else "unassigned from"} consumer '${change.consumerName}'" }
                changes.tryEmit(change)
            }
            return PulsarPartitionAssignmentAwareMessageConsumer(consumer, changes)
        }
    }
}
