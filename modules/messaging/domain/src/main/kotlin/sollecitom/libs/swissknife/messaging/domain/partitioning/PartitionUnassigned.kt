package sollecitom.libs.swissknife.messaging.domain.partitioning

/** [topicPartition] was taken from the consumer named [consumerName]. Equal when both are. */
class PartitionUnassigned(override val topicPartition: TopicPartition, override val consumerName: String) : PartitionAssignmentChange {

    override fun equals(other: Any?) = this === other || other is PartitionUnassigned && topicPartition == other.topicPartition && consumerName == other.consumerName

    override fun hashCode() = 31 * topicPartition.hashCode() + consumerName.hashCode()

    override fun toString() = "PartitionUnassigned(topicPartition=$topicPartition, consumerName=$consumerName)"
}
