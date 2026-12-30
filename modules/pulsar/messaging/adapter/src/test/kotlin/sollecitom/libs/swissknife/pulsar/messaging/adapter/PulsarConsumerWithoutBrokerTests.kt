package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isNotNull
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

/* Creating a client or a consumer doesn't connect, so these need no broker. */
@TestInstance(PER_CLASS)
class PulsarConsumerWithoutBrokerTests {

    // Built without newClient, so without a message size limit. Nothing listens on port 1.
    private val withoutLimit = PulsarClient.builder().serviceUrl("pulsar://localhost:1").build()

    @Test
    fun `an ordered consumer of a client without a message size limit is refused, as a producer is`() {

        val attempt = catchingFailures { withoutLimit.newMessageConsumer(setOf(Topic.scalable(Name("orders"))), consumerName = Name("consumer"), subscriptionName = Name("subscription"), schema = Schema.string()) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>().transform { it.message }.isNotNull().contains("newClient")
    }

    @Test
    fun `a shared consumer of a client without a message size limit is refused, as a producer is`() {

        val attempt = catchingFailures { withoutLimit.newSharedMessageConsumer(setOf(Topic.scalable(Name("orders"))), consumerName = Name("consumer"), subscriptionName = Name("subscription"), schema = Schema.string()) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>().transform { it.message }.isNotNull().contains("newClient")
    }

    @AfterAll
    fun closeClient() = withoutLimit.close()
}
