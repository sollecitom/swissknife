package sollecitom.libs.swissknife.messaging.domain.partitioning

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class TopicPartitionTests {

    private val topic = Topic.persistent(Name("orders"))

    @Nested
    @TestInstance(PER_CLASS)
    inner class Creation {

        @Test
        fun `a topic partition names its topic and partition`() {

            val partition = TopicPartition(topic, Topic.Partition.of(3))

            assertThat(partition.topic).isEqualTo(topic)
            assertThat(partition.partition).isEqualTo(Topic.Partition.of(3))
        }

        @Test
        fun `topic partitions are equal when their topic and partition are`() {

            assertThat(TopicPartition(topic, Topic.Partition.of(1))).isEqualTo(TopicPartition(Topic.persistent(Name("orders")), Topic.Partition.of(1)))
            assertThat(TopicPartition(topic, Topic.Partition.of(1)).hashCode()).isEqualTo(TopicPartition(Topic.persistent(Name("orders")), Topic.Partition.of(1)).hashCode())
            assertThat(TopicPartition(topic, Topic.Partition.of(1))).isNotEqualTo(TopicPartition(topic, Topic.Partition.of(2)))
            assertThat(TopicPartition(topic, Topic.Partition.of(1))).isNotEqualTo(TopicPartition(Topic.persistent(Name("payments")), Topic.Partition.of(1)))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class PartitionAssignment {

        private val topicPartition = TopicPartition(topic, Topic.Partition.of(1))

        @Test
        fun `an assignment names the partition and the consumer`() {

            val assigned = PartitionAssigned(topicPartition, "consumer-1")

            assertThat(assigned.topicPartition).isEqualTo(topicPartition)
            assertThat(assigned.consumerName).isEqualTo("consumer-1")
        }

        @Test
        fun `an unassignment names the partition and the consumer`() {

            val unassigned = PartitionUnassigned(topicPartition, "consumer-1")

            assertThat(unassigned.topicPartition).isEqualTo(topicPartition)
            assertThat(unassigned.consumerName).isEqualTo("consumer-1")
        }

        @Test
        fun `changes are equal when their kind, partition and consumer are`() {

            assertThat(PartitionAssigned(topicPartition, "consumer-1")).isEqualTo(PartitionAssigned(topicPartition, "consumer-1"))
            assertThat(PartitionAssigned(topicPartition, "consumer-1").hashCode()).isEqualTo(PartitionAssigned(topicPartition, "consumer-1").hashCode())
            assertThat(PartitionUnassigned(topicPartition, "consumer-1")).isEqualTo(PartitionUnassigned(topicPartition, "consumer-1"))
            assertThat(PartitionUnassigned(topicPartition, "consumer-1").hashCode()).isEqualTo(PartitionUnassigned(topicPartition, "consumer-1").hashCode())
            assertThat(PartitionAssigned(topicPartition, "consumer-1")).isNotEqualTo(PartitionAssigned(topicPartition, "consumer-2"))
            assertThat<PartitionAssignmentChange>(PartitionAssigned(topicPartition, "consumer-1")).isNotEqualTo(PartitionUnassigned(topicPartition, "consumer-1"))
        }
    }
}
