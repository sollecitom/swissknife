package sollecitom.libs.swissknife.messaging.domain.topic

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@OptIn(KeepsUnrecognisedTopicKinds::class)
@TestInstance(PER_CLASS)
class TopicTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class ScalableTopic {

        @Test
        fun `creating a scalable topic`() {

            val name = Name("orders")
            val topic = Topic.scalable(name)

            assertThat(topic.kind).isEqualTo(Topic.Kind.Scalable)
            assertThat(topic.name).isEqualTo(name)
            assertThat(topic.namespace).isEqualTo(Topic.Namespace.default)
        }

        @Test
        fun `creating a scalable topic with namespace`() {

            val name = Name("orders")
            val namespace = Topic.Namespace(Name("my-tenant"), Name("my-namespace"))
            val topic = Topic.scalable(name, namespace)

            assertThat(topic.kind).isEqualTo(Topic.Kind.Scalable)
            assertThat(topic.namespace).isEqualTo(namespace)
        }

        @Test
        fun `a scalable topic without namespace is in public default`() {

            val topic = Topic.scalable(Name("orders"))

            assertThat(topic.fullName.value).isEqualTo("topic://public/default/orders")
        }

        @Test
        fun `a topic without namespace round-trips through its full name`() {

            val topic = Topic.scalable(Name("orders"))

            val parsed = Topic.parse(topic.fullName.value)

            assertThat(parsed).isEqualTo(topic)
        }

        @Test
        fun `scalable topic full name with namespace`() {

            val namespace = Topic.Namespace(Name("tenant1"), Name("ns1"))
            val topic = Topic.scalable(Name("orders"), namespace)

            assertThat(topic.fullName.value).isEqualTo("topic://tenant1/ns1/orders")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Parsing {

        @Test
        fun `a protocol of Pulsar's earlier topics is refused`() {

            val results = listOf("persistent://my-tenant/my-namespace/my-topic", "non-persistent://my-tenant/my-namespace/my-topic").map { catchingFailures { Topic.parse(it) } }

            results.forEach { assertThat(it).isFailure().isInstanceOf<IllegalStateException>() }
        }

        @Test
        fun `parsing a scalable topic`() {

            val topic = Topic.parse("topic://my-tenant/my-namespace/my-topic")

            assertThat(topic).isEqualTo(Topic.scalable(Name("my-topic"), Topic.Namespace(Name("my-tenant"), Name("my-namespace"))))
            assertThat(topic.kind).isEqualTo(Topic.Kind.Scalable)
            assertThat(topic.fullName).isEqualTo(Name("topic://my-tenant/my-namespace/my-topic"))
        }

        @Test
        fun `a topic of an unknown kind is refused, naming the known protocols`() {

            val result = catchingFailures { Topic.of(Name("unknown"), name = Name("test")) }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>().transform { it.message }.isNotNull().contains("'topic'")
        }

        @Test
        fun `topics of different kinds with the same namespace and name differ`() {

            assertThat(Topic.scalable(Name("orders"))).isNotEqualTo(Topic.parse("future://public/default/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep))
        }

        @Test
        fun `a protocol no known kind has is refused by default`() {

            val result = catchingFailures { Topic.parse("future://tenant/namespace/orders") }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>()
        }

        @Test
        fun `a protocol no known kind has is kept when asked, equal by protocol`() {

            val topic = Topic.parse("future://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)

            assertThat(topic.kind).isInstanceOf<Topic.Kind.Unrecognised>()
            assertThat(topic.protocol).isEqualTo(Name("future"))
            assertThat(topic.fullName).isEqualTo(Name("future://tenant/namespace/orders"))
            assertThat(topic).isEqualTo(Topic.parse("future://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep))
            assertThat(topic.kind.hashCode()).isEqualTo(Topic.parse("future://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep).kind.hashCode())
            assertThat(topic).isNotEqualTo(Topic.parse("later://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep))
        }

        @Test
        fun `a known protocol is read as its kind even when unknown ones are kept`() {

            val topic = Topic.parse("topic://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)

            assertThat(topic.kind).isEqualTo(Topic.Kind.Scalable)
        }

        @Test
        fun `parsing a topic with underscores in its tenant, namespace and name`() {

            val rawTopic = "topic://my_tenant/my_namespace/my_topic"

            val topic = Topic.parse(rawTopic)

            assertThat(topic.name).isEqualTo(Name("my_topic"))
            assertThat(topic.namespace).isEqualTo(Topic.Namespace(Name("my_tenant"), Name("my_namespace")))
        }

        @Test
        fun `parsing a topic with trailing characters outside the allowed alphabet`() {

            val invalidTopic = "topic://my-tenant/my-namespace/my-topic?"

            val result = catchingFailures { Topic.parse(invalidTopic) }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>()
        }

        @Test
        fun `parsing an invalid topic format`() {

            val invalidTopic = "not-a-valid-topic"

            val result = catchingFailures { Topic.parse(invalidTopic) }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>()
        }

        @Test
        fun `parsing a topic with too many parts`() {

            val invalidTopic = "topic://a/b/c/d/e/f"

            val result = catchingFailures { Topic.parse(invalidTopic) }

            assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
        }

        @Test
        fun `round-trip parsing of a scalable topic`() {

            val namespace = Topic.Namespace(Name("tenant1"), Name("ns1"))
            val original = Topic.scalable(Name("orders"), namespace)

            val parsed = Topic.parse(original.fullName.value)

            assertThat(parsed).isEqualTo(original)
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class OfFactory {

        @Test
        fun `creating a topic with the scalable protocol name`() {

            val topic = Topic.of(Topic.Kind.Scalable.protocol, name = Name("test"))

            assertThat(topic.kind).isEqualTo(Topic.Kind.Scalable)
        }

        @Test
        fun `creating a topic with unknown protocol`() {

            val result = catchingFailures { Topic.of(Name("unknown"), name = Name("test")) }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ReservedSequences {

        @Test
        fun `no part of a topic's name may contain a sequence the message ID format reserves`() {

            Topic.reservedSequences.forEach { reserved ->
                val partsAndTopics = mapOf(
                    "tenant" to { Topic.scalable(Name("orders"), Topic.Namespace(Name("a${reserved}b"), Name("namespace"))) },
                    "namespace" to { Topic.scalable(Name("orders"), Topic.Namespace(Name("tenant"), Name("a${reserved}b"))) },
                    "name" to { Topic.scalable(Name("a${reserved}b"), Topic.Namespace(Name("tenant"), Name("namespace"))) },
                )
                partsAndTopics.forEach { (part, topic) ->

                    val result = catchingFailures { topic() }

                    assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().all {
                        contains("topic's $part")
                        contains(reserved)
                    }
                }
            }
        }

        @Test
        fun `parsing a topic whose name contains a reserved sequence is refused`() {

            val result = catchingFailures { Topic.parse("topic://tenant/namespace/orders-:ID:01") }

            assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
        }

        @Test
        fun `parts may contain the separators' characters on their own`() {

            val topic = Topic.parse("topic://tenant/name-space/orders:v1-TOPIC")

            assertThat(topic.name).isEqualTo(Name("orders:v1-TOPIC"))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Partition {

        @Test
        fun `a partition holds its id`() {

            val partition = Topic.Partition.of(0)

            assertThat(partition.id).isEqualTo(0L)
        }

        @Test
        fun `a negative id is refused`() {

            val result = catchingFailures { Topic.Partition.of(-1) }

            assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
        }

        @Test
        fun `partitions are equal when their ids are`() {

            assertThat(Topic.Partition.of(7)).isEqualTo(Topic.Partition.of(7))
            assertThat(Topic.Partition.of(7).hashCode()).isEqualTo(Topic.Partition.of(7).hashCode())
            assertThat(Topic.Partition.of(7)).isNotEqualTo(Topic.Partition.of(8))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Equality {

        @Test
        fun `two topics with same properties are equal`() {

            val topic1 = Topic.scalable(Name("orders"))
            val topic2 = Topic.scalable(Name("orders"))

            assertThat(topic1).isEqualTo(topic2)
        }

        @Test
        fun `two topics with same properties have same hash code`() {

            val topic1 = Topic.scalable(Name("orders"))
            val topic2 = Topic.scalable(Name("orders"))

            assertThat(topic1.hashCode()).isEqualTo(topic2.hashCode())
        }
    }
}
