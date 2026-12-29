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
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class TenantAgnosticTopicTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class Creation {

        @Test
        fun `creating a persistent tenant-agnostic topic`() {

            val topic = TenantAgnosticTopic.persistent(Name("my-namespace"), Name("my-topic"))

            assertThat(topic.kind).isEqualTo(Topic.Kind.Persistent)
            assertThat(topic.name).isEqualTo(Name("my-topic"))
            assertThat(topic.namespaceName).isEqualTo(Name("my-namespace"))
        }

        @Test
        fun `creating a non-persistent tenant-agnostic topic`() {

            val topic = TenantAgnosticTopic.nonPersistent(Name("my-namespace"), Name("my-topic"))

            assertThat(topic.kind).isEqualTo(Topic.Kind.NonPersistent)
        }

        @Test
        fun `full name of a persistent tenant-agnostic topic`() {

            val topic = TenantAgnosticTopic.persistent(Name("ns1"), Name("events"))

            assertThat(topic.fullName.value).isEqualTo("persistent://ns1/events")
        }

        @Test
        fun `full name of a non-persistent tenant-agnostic topic`() {

            val topic = TenantAgnosticTopic.nonPersistent(Name("ns1"), Name("events"))

            assertThat(topic.fullName.value).isEqualTo("non-persistent://ns1/events")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class WithTenant {

        @Test
        fun `adding a tenant to a persistent topic`() {

            val agnosticTopic = TenantAgnosticTopic.persistent(Name("ns1"), Name("orders"))
            val tenant = Name("tenant-a")

            val topic = agnosticTopic.withTenant(tenant)

            assertThat(topic.kind).isEqualTo(Topic.Kind.Persistent)
            assertThat(topic.name).isEqualTo(Name("orders"))
            assertThat(topic.namespace).isNotNull()
            assertThat(topic.namespace.tenant).isEqualTo(tenant)
            assertThat(topic.namespace.name).isEqualTo(Name("ns1"))
        }

        @Test
        fun `adding a tenant to a non-persistent topic`() {

            val agnosticTopic = TenantAgnosticTopic.nonPersistent(Name("ns1"), Name("orders"))
            val tenant = Name("tenant-b")

            val topic = agnosticTopic.withTenant(tenant)

            assertThat(topic.kind).isEqualTo(Topic.Kind.NonPersistent)
        }

        @Test
        fun `adding a tenant to a scalable topic`() {

            val topic = TenantAgnosticTopic.scalable(Name("ns1"), Name("orders")).withTenant(Name("tenant-c"))

            assertThat(topic).isEqualTo(Topic.scalable(Name("orders"), Topic.Namespace(Name("tenant-c"), Name("ns1"))))
        }

        @Test
        fun `parsing a scalable tenant-agnostic topic`() {

            val topic = TenantAgnosticTopic.parse("topic://ns1/orders")

            assertThat(topic).isEqualTo(TenantAgnosticTopic.scalable(Name("ns1"), Name("orders")))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Parsing {

        @Test
        fun `parsing a valid persistent tenant-agnostic topic`() {

            val rawTopic = "persistent://my-namespace/my-topic"

            val topic = TenantAgnosticTopic.parse(rawTopic)

            assertThat(topic.kind).isEqualTo(Topic.Kind.Persistent)
            assertThat(topic.namespaceName).isEqualTo(Name("my-namespace"))
            assertThat(topic.name).isEqualTo(Name("my-topic"))
        }

        @Test
        fun `parsing a valid non-persistent tenant-agnostic topic`() {

            val rawTopic = "non-persistent://my-namespace/my-topic"

            val topic = TenantAgnosticTopic.parse(rawTopic)

            assertThat(topic.kind).isEqualTo(Topic.Kind.NonPersistent)
        }

        @Test
        fun `parsing a tenant-agnostic topic with underscores in its namespace and name`() {

            val rawTopic = "persistent://my_namespace/my_topic"

            val topic = TenantAgnosticTopic.parse(rawTopic)

            assertThat(topic.namespaceName).isEqualTo(Name("my_namespace"))
            assertThat(topic.name).isEqualTo(Name("my_topic"))
        }

        @Test
        fun `parsing an invalid format`() {

            val result = runCatching { TenantAgnosticTopic.parse("invalid") }

            assertThat(result).isFailure().isInstanceOf<IllegalStateException>()
        }

        @Test
        fun `parsing with too many parts`() {

            val result = runCatching { TenantAgnosticTopic.parse("persistent://a/b/c/d/e") }

            assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ReservedSequences {

        @Test
        fun `neither a template's namespace nor its name may contain a sequence the message ID format reserves`() {

            Topic.reservedSequences.forEach { reserved ->
                val partsAndTemplates = mapOf(
                    "namespace" to { TenantAgnosticTopic.persistent(Name("a${reserved}b"), Name("orders")) },
                    "name" to { TenantAgnosticTopic.scalable(Name("namespace"), Name("a${reserved}b")) },
                )
                partsAndTemplates.forEach { (part, template) ->

                    val result = catchingFailures { template() }

                    assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().all {
                        contains("topic's $part")
                        contains(reserved)
                    }
                }
            }
        }

        @Test
        fun `binding a template to a tenant containing a reserved sequence is refused`() {

            val result = catchingFailures { TenantAgnosticTopic.persistent(Name("namespace"), Name("orders")).withTenant(Name("a-:ID:b")) }

            assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Equality {

        @Test
        fun `templates are equal when their kind, namespace name and name are`() {

            assertThat(TenantAgnosticTopic.persistent(Name("ns1"), Name("orders"))).isEqualTo(TenantAgnosticTopic.of(Topic.Kind.Persistent, Name("ns1"), Name("orders")))
            assertThat(TenantAgnosticTopic.persistent(Name("ns1"), Name("orders")).hashCode()).isEqualTo(TenantAgnosticTopic.of(Topic.Kind.Persistent, Name("ns1"), Name("orders")).hashCode())
            assertThat(TenantAgnosticTopic.persistent(Name("ns1"), Name("orders"))).isNotEqualTo(TenantAgnosticTopic.scalable(Name("ns1"), Name("orders")))
            assertThat(TenantAgnosticTopic.persistent(Name("ns1"), Name("orders"))).isNotEqualTo(TenantAgnosticTopic.persistent(Name("ns2"), Name("orders")))
        }
    }
}
