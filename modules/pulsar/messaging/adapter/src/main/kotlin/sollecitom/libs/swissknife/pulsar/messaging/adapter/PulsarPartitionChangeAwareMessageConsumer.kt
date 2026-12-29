package sollecitom.libs.swissknife.pulsar.messaging.adapter

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.apache.pulsar.client.api.*
import sollecitom.libs.swissknife.messaging.domain.partitioning.TopicPartition
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.asTopicWithoutPartition
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.messaging.domain.message.consumer.PartitionAssignmentChangesAwareMessageConsumer
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionUnassigned
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

private class PulsarPartitionChangeAwareMessageConsumer<out VALUE>(override val topics: Set<Topic>, initializeConsumer: (Set<Topic>) -> ConsumerBuilder<VALUE>) : PartitionAssignmentChangesAwareMessageConsumer<VALUE> {

    private val listener by lazy { EmittingConsumerEventListener() }
    private val messageConsumer by lazy { PulsarMessageConsumer(topics) { initializeConsumer(topics).subscriptionType(SubscriptionType.Failover).consumerEventListener(listener) } }
    override val partitionAssignmentChanges: SharedFlow<PartitionAssignmentChange> get() = listener.changes

    override val name get() = messageConsumer.name
    override val subscriptionName get() = messageConsumer.subscriptionName

    override suspend fun receive() = messageConsumer.receive()

    override suspend fun start() = messageConsumer.start()

    override suspend fun stop() = messageConsumer.stop()

    override fun close() = messageConsumer.close()

    private class EmittingConsumerEventListener : ConsumerEventListener {

        val changes = MutableSharedFlow<PartitionAssignmentChange>(extraBufferCapacity = Int.MAX_VALUE)

        override fun becameActive(consumer: Consumer<*>, partitionId: Int) = emit(change = PartitionAssigned(consumer.topicPartition(partitionId), consumer.consumerName))

        override fun becameInactive(consumer: Consumer<*>, partitionId: Int) = emit(change = PartitionUnassigned(consumer.topicPartition(partitionId), consumer.consumerName))

        private fun Consumer<*>.topicPartition(partitionId: Int) = TopicPartition(topic.asTopicWithoutPartition(), Topic.Partition.of(partitionId.toLong()))

        private fun emit(change: PartitionAssignmentChange) {

            logger.debug { "Partition ${change.topicPartition.partition.id} of topic '${change.topicPartition.topic}' was ${if (change is PartitionAssigned) "assigned to" else "unassigned from"} consumer '${change.consumerName}'" }
            changes.tryEmit(change)
        }

        companion object : Loggable()
    }

    companion object
}

fun <VALUE> PulsarClient.newMessageConsumer(topics: Set<Topic>, initializeConsumer: (Set<Topic>) -> ConsumerBuilder<VALUE>): MessageConsumer<VALUE> = PulsarMessageConsumer(topics, initializeConsumer)

fun <VALUE> PulsarClient.newMessageConsumer(topic: Topic, initializeConsumer: (Set<Topic>) -> ConsumerBuilder<VALUE>) = newMessageConsumer(topics = setOf(topic), initializeConsumer)

fun <VALUE> PulsarClient.newPartitionAssignmentAwareMessageConsumer(topics: Set<Topic>, initializeConsumer: (Set<Topic>) -> ConsumerBuilder<VALUE>): PartitionAssignmentChangesAwareMessageConsumer<VALUE> = PulsarPartitionChangeAwareMessageConsumer(topics, initializeConsumer)