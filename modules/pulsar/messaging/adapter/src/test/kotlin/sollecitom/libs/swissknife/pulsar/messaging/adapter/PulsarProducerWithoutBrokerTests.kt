package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.topic.KeepsUnrecognisedTopicKinds
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.utils.newClient
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test

@TestInstance(PER_CLASS)
class PulsarProducerWithoutBrokerTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")
    // Nothing listens on port 1.
    private val unreachable = configuration.newClient(Environment.from(configuration.brokerUrl.name to "pulsar://localhost:1", configuration.connectionTimeout.name to "1s", configuration.operationTimeout.name to "2s"))

    @Test
    fun `a producer that can't reach the broker fails as unavailable and not published, as creating the producer`() = test {

        val producer = unreachable.newMessageProducer(Name("producer"), Topic.scalable(Name("orders")), Schema.string())

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }

        assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
            transform { it.problem }.isInstanceOf<Problem.Unavailable>()
            transform { it.effect }.isEqualTo(Effect.NotPublished)
        }
    }

    @OptIn(KeepsUnrecognisedTopicKinds::class)
    @Test
    fun `a producer of a topic kind this client can't address is refused before contacting the broker`() = test {

        val unrecognised = Topic.parse("future://tenant/namespace/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)
        val producer = unreachable.newMessageProducer(Name("producer"), unrecognised, Schema.string())

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }

        assertThat(result).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `a client built without a message size limit can't make producers`() {

        PulsarClient.builder().serviceUrl("pulsar://localhost:1").build().use { client ->

            val attempt = catchingFailures { client.newMessageProducer(Name("producer"), Topic.scalable(Name("orders")), Schema.string()) }

            assertThat(attempt).failedThrowing<IllegalArgumentException>()
        }
    }

    @AfterAll
    fun closeClient() = unreachable.close()
}
