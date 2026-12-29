package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.MayHaveBeenPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect.NotPublished
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Unavailable
import sollecitom.libs.swissknife.kotlin.extensions.throwables.causes
import org.apache.pulsar.client.api.PulsarClientException
import org.apache.pulsar.client.api.SchemaSerializationException

/** How a Pulsar client failure maps onto [sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed]'s problem and effect. */
internal object PulsarPublishingFailures {

    /** A failure creating the producer: nothing was sent yet. */
    fun ofCreation(failure: Exception): Pair<Problem, Effect> = problemOf(failure) to NotPublished

    /** A failure sending a message: a refusal or a full memory limit comes before transmission; anything else may follow it. */
    fun ofSend(failure: Exception): Pair<Problem, Effect> {

        val problem = problemOf(failure)
        val effect = if (problem is Refused || problem == Unavailable.MemoryLimitFull) NotPublished else MayHaveBeenPublished
        return problem to effect
    }

    private fun problemOf(failure: Exception): Problem = when {
        failure is SchemaSerializationException || failure.causes.any { it is SchemaSerializationException } -> Refused.NotEncodable
        else -> when (failure) {
            is PulsarClientException.InvalidMessageException -> Refused.TooLarge
            is PulsarClientException.TopicDoesNotExistException, is PulsarClientException.NotFoundException -> Refused.MissingTopic
            is PulsarClientException.IncompatibleSchemaException -> Refused.IncompatibleSchema
            is PulsarClientException.AlreadyClosedException -> Refused.ProducerClosed
            is PulsarClientException.MemoryBufferIsFullError, is PulsarClientException.ProducerQueueIsFullError -> Unavailable.MemoryLimitFull
            is PulsarClientException.TimeoutException -> Unavailable.Timeout
            is PulsarClientException.ConnectException, is PulsarClientException.LookupException -> Unavailable.Connection
            else -> Unavailable.Other
        }
    }
}
