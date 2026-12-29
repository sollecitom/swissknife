package sollecitom.libs.swissknife.messaging.domain.partitioning

import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/** A partition of a topic, named one way across the domain. Equal when the topic and the partition are. */
class TopicPartition(val topic: Topic, val partition: Topic.Partition) {

    override fun equals(other: Any?) = this === other || other is TopicPartition && topic == other.topic && partition == other.partition

    override fun hashCode() = 31 * topic.hashCode() + partition.hashCode()

    override fun toString() = "TopicPartition(topic=$topic, partition=${partition.id})"
}
