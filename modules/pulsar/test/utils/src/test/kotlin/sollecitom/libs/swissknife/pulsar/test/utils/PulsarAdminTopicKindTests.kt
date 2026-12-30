package sollecitom.libs.swissknife.pulsar.test.utils

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import org.apache.avro.SchemaBuilder
import org.apache.pulsar.client.admin.PulsarAdmin
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.KeepsUnrecognisedTopicKinds
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/* The admin points at a port nothing listens on, so a refusal that came after contacting the broker would fail differently. */
@OptIn(KeepsUnrecognisedTopicKinds::class)
@TestInstance(PER_CLASS)
class PulsarAdminTopicKindTests {

    private val unreachable = PulsarAdmin.builder().serviceHttpUrl("http://localhost:1").build()
    private val unrecognised = Topic.parse("future://public/default/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)

    @Test
    fun `ensuring a topic of an unrecognised kind exists is refused by name before contacting the broker`() {

        val result = catchingFailures { unreachable.ensureTopicExists(unrecognised) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("future://public/default/orders")
    }

    @Test
    fun `ensuring a topic of an unrecognised kind exists with a schema is refused by name before contacting the broker`() {

        val schema = SchemaBuilder.record("Order").fields().requiredString("id").endRecord()

        val result = catchingFailures { unreachable.ensureTopicExistsWithSchema(unrecognised, schema) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("future://public/default/orders")
    }

    @AfterAll
    fun closeAdmin() = unreachable.close()
}
