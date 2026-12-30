package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.message.consumer.PartitionAssignmentChangesAwareMessageConsumer

/** An ordered Pulsar consumer that reports which partitions, segments here, it holds, and is [ReadinessAwareMessageConsumer] as every Pulsar consumer is. */
interface ReadinessAwarePartitionAssignmentAwareMessageConsumer<out VALUE> : ReadinessAwareMessageConsumer<VALUE>, PartitionAssignmentChangesAwareMessageConsumer<VALUE>
