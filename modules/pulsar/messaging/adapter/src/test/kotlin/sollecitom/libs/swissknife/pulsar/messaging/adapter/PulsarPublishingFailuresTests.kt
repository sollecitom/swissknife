package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.MayHaveBeenPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.NotPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Unavailable
import org.apache.pulsar.client.api.PulsarClientException
import org.apache.pulsar.client.api.SchemaSerializationException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class PulsarPublishingFailuresTests {

    @Test
    fun `send failures that come before transmission are not published`() {

        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.InvalidMessageException("too large"))).isEqualTo(Refused.TooLarge to NotPublished)
        assertThat(PulsarPublishingFailures.ofSend(SchemaSerializationException("bad value"))).isEqualTo(Refused.NotEncodable to NotPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException("wrapped", SchemaSerializationException("bad value")))).isEqualTo(Refused.NotEncodable to NotPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.AlreadyClosedException("closed"))).isEqualTo(Refused.ProducerClosed to NotPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.MemoryBufferIsFullError("full"))).isEqualTo(Unavailable.MemoryLimitFull to NotPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.ProducerQueueIsFullError("full"))).isEqualTo(Unavailable.MemoryLimitFull to NotPublished)
    }

    @Test
    fun `send failures after transmission may have been published`() {

        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.TimeoutException("slow"))).isEqualTo(Unavailable.Timeout to MayHaveBeenPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException.ConnectException("gone"))).isEqualTo(Unavailable.Connection to MayHaveBeenPublished)
        assertThat(PulsarPublishingFailures.ofSend(PulsarClientException("something else"))).isEqualTo(Unavailable.Other to MayHaveBeenPublished)
    }

    @Test
    fun `creation failures are never published`() {

        assertThat(PulsarPublishingFailures.ofCreation(PulsarClientException.TopicDoesNotExistException("missing"))).isEqualTo(Refused.MissingTopic to NotPublished)
        assertThat(PulsarPublishingFailures.ofCreation(PulsarClientException.NotFoundException("missing"))).isEqualTo(Refused.MissingTopic to NotPublished)
        assertThat(PulsarPublishingFailures.ofCreation(PulsarClientException.IncompatibleSchemaException("incompatible"))).isEqualTo(Refused.IncompatibleSchema to NotPublished)
        assertThat(PulsarPublishingFailures.ofCreation(PulsarClientException.LookupException("no broker"))).isEqualTo(Unavailable.Connection to NotPublished)
        assertThat(PulsarPublishingFailures.ofCreation(PulsarClientException.TimeoutException("slow"))).isEqualTo(Unavailable.Timeout to NotPublished)
    }
}
