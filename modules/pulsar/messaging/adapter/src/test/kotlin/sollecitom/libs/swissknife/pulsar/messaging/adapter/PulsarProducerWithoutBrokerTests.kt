package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import org.apache.pulsar.client.api.PulsarClient
import org.apache.pulsar.client.api.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import java.util.concurrent.TimeUnit.SECONDS

@TestInstance(PER_CLASS)
class PulsarProducerWithoutBrokerTests {

    private val unreachable = PulsarClient.builder().serviceUrl("pulsar://localhost:1").operationTimeout(2, SECONDS).connectionTimeout(1, SECONDS).build()

    @Test
    fun `a producer that can't reach the broker fails as unavailable and not published, as creating the producer`() = test {

        val producer = unreachable.newMessageProducer(Name("producer"), Topic.persistent(Name("orders")), Schema.STRING)

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }

        assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
            transform { it.problem }.isInstanceOf<Problem.Unavailable>()
            transform { it.effect }.isEqualTo(Effect.NotPublished)
        }
    }

    @AfterAll
    fun closeClient() = unreachable.close()
}
