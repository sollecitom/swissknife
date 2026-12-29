package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isSameInstanceAs
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.MayHaveBeenPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.NotPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Unavailable
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed
import org.apache.pulsar.client.api.PulsarClientException as V4PulsarClientException

@TestInstance(PER_CLASS)
class PulsarPublishingFailuresTests {

    private val topic = Topic.scalable(Name("orders"))

    @Test
    fun `send failures that come before transmission are not published`() {

        assertThat(send(ValueTooLarge(size = 11, limit = 10))).isEqualTo(Refused.TooLarge to NotPublished)
        assertThat(send(PulsarClientException("wrapped", V4PulsarClientException.InvalidMessageException("too large after compression")))).isEqualTo(Refused.TooLarge to NotPublished)
        assertThat(send(ValueEncodingFailed(IllegalArgumentException("bad value")))).isEqualTo(Refused.NotEncodable to NotPublished)
        assertThat(send(PulsarClientException("wrapped", ValueEncodingFailed(IllegalArgumentException("bad value"))))).isEqualTo(Refused.NotEncodable to NotPublished)
        assertThat(send(PulsarClientException.MemoryBufferIsFullException("full"))).isEqualTo(Unavailable.MemoryLimitFull to NotPublished)
        assertThat(send(PulsarClientException.ProducerQueueIsFullException("full"))).isEqualTo(Unavailable.MemoryLimitFull to NotPublished)
    }

    @Test
    fun `send failures that can follow transmission may have been published`() {

        assertThat(send(PulsarClientException.AlreadyClosedException("closed while pending"))).isEqualTo(Unavailable.ClosedWhileSending to MayHaveBeenPublished)
        assertThat(send(PulsarClientException.TimeoutException("slow"))).isEqualTo(Unavailable.Timeout to MayHaveBeenPublished)
        assertThat(send(PulsarClientException.ConnectException("gone"))).isEqualTo(Unavailable.Connection to MayHaveBeenPublished)
        assertThat(send(PulsarClientException.NotConnectedException("not connected"))).isEqualTo(Unavailable.Connection to MayHaveBeenPublished)
        assertThat(send(PulsarClientException("something else"))).isEqualTo(Unavailable.Other to MayHaveBeenPublished)
    }

    @Test
    fun `creation failures are never published`() {

        assertThat(creation(PulsarClientException.NotFoundException("missing"))).isEqualTo(Refused.MissingTopic to NotPublished)
        assertThat(creation(PulsarClientException.IncompatibleSchemaException("incompatible"))).isEqualTo(Refused.IncompatibleSchema to NotPublished)
        assertThat(creation(PulsarClientException.AlreadyClosedException("client closed"))).isEqualTo(Refused.ProducerClosed to NotPublished)
        assertThat(creation(PulsarClientException.ConnectException("no broker"))).isEqualTo(Unavailable.Connection to NotPublished)
        assertThat(creation(PulsarClientException.TimeoutException("slow"))).isEqualTo(Unavailable.Timeout to NotPublished)
    }

    @Test
    fun `the failure names the topic and keeps Pulsar's exception as its cause`() {

        val cause = PulsarClientException.TimeoutException("slow")

        val failure = PulsarPublishingFailures.ofSend(topic, cause)

        assertThat(failure.topic).isEqualTo(topic)
        assertThat(failure.cause).isSameInstanceAs(cause)
    }

    private fun send(failure: Exception): Pair<Problem, Effect> = PulsarPublishingFailures.ofSend(topic, failure).classification()

    private fun creation(failure: Exception): Pair<Problem, Effect> = PulsarPublishingFailures.ofCreation(topic, failure).classification()

    private fun MessagePublishingFailed.classification() = problem to effect
}
