package sollecitom.libs.swissknife.messaging.domain.partitioning

/** [topicPartition] was assigned to the consumer named [consumerName]. Equal when both are. */
class PartitionAssigned(override val topicPartition: TopicPartition, override val consumerName: String) : PartitionAssignmentChange {

    override fun equals(other: Any?) = this === other || other is PartitionAssigned && topicPartition == other.topicPartition && consumerName == other.consumerName

    override fun hashCode() = 31 * topicPartition.hashCode() + consumerName.hashCode()

    override fun toString() = "PartitionAssigned(topicPartition=$topicPartition, consumerName=$consumerName)"
}
