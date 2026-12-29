package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import org.apache.pulsar.client.api.PulsarClient
import org.apache.pulsar.client.api.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.KeepsUnrecognisedTopicKinds
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage

@OptIn(KeepsUnrecognisedTopicKinds::class)
@TestInstance(PER_CLASS)
class PulsarScalableTopicRefusalTests {

    private val unreachable = PulsarClient.builder().serviceUrl("pulsar://localhost:1").build()
    private val scalable = Topic.scalable(Name("orders"))

    @Test
    fun `producing to a scalable topic is refused by name before connecting`() = test {

        val producer = unreachable.newMessageProducer(Name("producer"), scalable, Schema.STRING)

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("topic://public/default/orders")
    }

    @Test
    fun `subscribing to a scalable topic is refused by name before connecting`() {

        val result = catchingFailures { unreachable.newConsumer(Schema.STRING).topics(scalable) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("topic://public/default/orders")
    }

    @Test
    fun `producing to a topic of an unrecognised kind is refused by name before connecting`() = test {

        val unrecognised = Topic.parse("future://public/default/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)
        val producer = unreachable.newMessageProducer(Name("producer"), unrecognised, Schema.STRING)

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>().transform { it.message }.isNotNull().contains("future://public/default/orders")
    }

    @AfterAll
    fun closeClient() = unreachable.close()
}
