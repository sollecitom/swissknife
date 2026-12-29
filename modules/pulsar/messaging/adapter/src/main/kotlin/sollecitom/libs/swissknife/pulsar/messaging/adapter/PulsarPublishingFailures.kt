package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.MayHaveBeenPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.NotPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Unavailable
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import org.apache.pulsar.client.api.PulsarClientException
import org.apache.pulsar.client.api.SchemaSerializationException

/** How a Pulsar client failure maps onto [MessagePublishingFailed]. */
internal object PulsarPublishingFailures {

    /** A failure creating the producer: nothing was sent yet, so it's never published. */
    fun ofCreation(topic: Topic, failure: Exception): MessagePublishingFailed {

        val refusal = refusalOf(failure) ?: Refused.ProducerClosed.takeIf { failure is PulsarClientException.AlreadyClosedException }
        return if (refusal != null) MessagePublishingFailed.refused(topic, refusal, failure) else MessagePublishingFailed.unavailable(topic, unavailabilityOf(failure), NotPublished, failure)
    }

    /**
     * A failure sending a message. A refusal or a full memory limit comes before transmission, so it's never published; anything else may follow it.
     * A closed producer fails its pending sends too, including ones already written, so a send the adapter let through that then meets a closed producer may have been published.
     */
    fun ofSend(topic: Topic, failure: Exception): MessagePublishingFailed {

        val refusal = refusalOf(failure)
        if (refusal != null) return MessagePublishingFailed.refused(topic, refusal, failure)
        val unavailability = unavailabilityOf(failure)
        val effect = if (unavailability == Unavailable.MemoryLimitFull) NotPublished else MayHaveBeenPublished
        return MessagePublishingFailed.unavailable(topic, unavailability, effect, failure)
    }

    private fun refusalOf(failure: Exception): Refused? = when {
        failure is SchemaSerializationException || failure.causes.any { it is SchemaSerializationException } -> Refused.NotEncodable
        failure is PulsarClientException.InvalidMessageException -> Refused.TooLarge
        failure is PulsarClientException.TopicDoesNotExistException || failure is PulsarClientException.NotFoundException -> Refused.MissingTopic
        failure is PulsarClientException.IncompatibleSchemaException -> Refused.IncompatibleSchema
        else -> null
    }

    private fun unavailabilityOf(failure: Exception): Unavailable = when (failure) {
        is PulsarClientException.MemoryBufferIsFullError, is PulsarClientException.ProducerQueueIsFullError -> Unavailable.MemoryLimitFull
        is PulsarClientException.TimeoutException -> Unavailable.Timeout
        is PulsarClientException.ConnectException, is PulsarClientException.LookupException -> Unavailable.Connection
        is PulsarClientException.AlreadyClosedException -> Unavailable.ClosedWhileSending
        else -> Unavailable.Other
    }
}
