package sollecitom.libs.swissknife.messaging.domain.message.consumer

import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionedAwareMessageConsumer

/**
 * A consumer that reports which partitions of its topics it holds, through [partitionAssignmentChanges]. It is a [PartitionedAwareMessageConsumer], so a caller asking for
 * either gets it.
 */
interface PartitionAssignmentChangesAwareMessageConsumer<out VALUE> : PartitionedAwareMessageConsumer<VALUE>
