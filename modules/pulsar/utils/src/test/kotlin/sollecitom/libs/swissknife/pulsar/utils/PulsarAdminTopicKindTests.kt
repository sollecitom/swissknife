package sollecitom.libs.swissknife.pulsar.utils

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
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/* The admin points at a port nothing listens on, so a refusal that came after contacting the broker would fail differently. */
@TestInstance(PER_CLASS)
class PulsarAdminTopicKindTests {

    private val unreachable = PulsarAdmin.builder().serviceHttpUrl("http://localhost:1").build()
    private val scalable = Topic.scalable(Name("orders"))

    @Test
    fun `ensuring a scalable topic exists is refused by name before contacting the broker`() {

        val result = catchingFailures { unreachable.ensureTopicExists(scalable) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("topic://public/default/orders")
    }

    @Test
    fun `ensuring a scalable topic exists with a schema is refused by name before contacting the broker`() {

        val schema = SchemaBuilder.record("Order").fields().requiredString("id").endRecord()

        val result = catchingFailures { unreachable.ensureTopicExistsWithSchema(scalable, schema) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("topic://public/default/orders")
    }

    @AfterAll
    fun closeAdmin() = unreachable.close()
}
