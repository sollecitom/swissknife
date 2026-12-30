package sollecitom.libs.swissknife.messaging.domain.partitioning

import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer

/**
 * A consumer whose [partitionAssignmentChanges] say which partitions of its topics it holds, each assigned before it's unassigned. Each consumer reports only what it holds: a
 * partition assigned to it may still be held by its previous owner until that owner reports its own [PartitionUnassigned], so for a while two consumers can hold it.
 */
interface PartitionedAwareMessageConsumer<out VALUE> : MessageConsumer<VALUE>, PartitionAssignmentChangesAware
