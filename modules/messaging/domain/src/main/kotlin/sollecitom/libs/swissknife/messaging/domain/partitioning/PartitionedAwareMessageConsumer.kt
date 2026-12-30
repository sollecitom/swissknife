package sollecitom.libs.swissknife.messaging.domain.partitioning

import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer

/** A consumer whose [partitionAssignmentChanges] say which partitions of its topics it holds, each assigned before it's unassigned. */
interface PartitionedAwareMessageConsumer<out VALUE> : MessageConsumer<VALUE>, PartitionAssignmentChangesAware
