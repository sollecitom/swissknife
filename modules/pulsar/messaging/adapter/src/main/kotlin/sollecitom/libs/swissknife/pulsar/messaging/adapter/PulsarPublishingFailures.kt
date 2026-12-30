package sollecitom.libs.swissknife.pulsar.messaging.adapter

import org.apache.pulsar.client.api.v5.PulsarClientException
import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.MayHaveBeenPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.NotPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Unavailable
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed

/** How a failure producing with Pulsar's v5 client maps onto [MessagePublishingFailed]. */
internal object PulsarPublishingFailures {

    /** A failure creating the producer: nothing was sent yet, so it's never published. A client already closed refuses for good. */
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

    // Our own refusals are found anywhere in the chain, whatever Pulsar wraps them in. Pulsar's refusal of a size after compression is v4's InvalidMessageException, which v5's
    // exception mapping doesn't list, so it arrives wrapped, and the v4 API isn't on this module's classpath: it's matched by name.
    private fun refusalOf(failure: Exception): Refused? {

        val chain = sequenceOf(failure) + failure.causes
        return when {
            chain.any { it is ValueTooLarge } -> Refused.TooLarge
            chain.any { it is ValueEncodingFailed } -> Refused.NotEncodable
            isPulsarSizeRefusal(failure) -> Refused.TooLarge
            failure is PulsarClientException.NotFoundException -> Refused.MissingTopic
            failure is PulsarClientException.IncompatibleSchemaException -> Refused.IncompatibleSchema
            else -> null
        }
    }

    /** Whether [failure] is, or wraps, Pulsar's own refusal of a message's size after compression: v4's InvalidMessageException, matched by name. */
    fun isPulsarSizeRefusal(failure: Exception): Boolean = (sequenceOf(failure) + failure.causes).any { it.javaClass.name == V4_INVALID_MESSAGE }

    private fun unavailabilityOf(failure: Exception): Unavailable = when (failure) {
        is PulsarClientException.MemoryBufferIsFullException, is PulsarClientException.ProducerQueueIsFullException -> Unavailable.MemoryLimitFull
        is PulsarClientException.TimeoutException -> Unavailable.Timeout
        is PulsarClientException.ConnectException, is PulsarClientException.NotConnectedException -> Unavailable.Connection
        is PulsarClientException.AlreadyClosedException -> Unavailable.ClosedWhileSending
        else -> Unavailable.Other
    }

    private const val V4_INVALID_MESSAGE = "org.apache.pulsar.client.api.PulsarClientException\$InvalidMessageException"
}
