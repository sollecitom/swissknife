package sollecitom.libs.swissknife.messaging.domain.message.producer

import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/**
 * Producing a message to [topic] failed. [problem] says whether trying the same message again can help, and [effect] whether it may have been published anyway.
 * The messaging system's own failure is the [cause]. A refusal is never published; see [refused] and [unavailable].
 */
class MessagePublishingFailed private constructor(val topic: Topic, val problem: Problem, val effect: Effect, cause: Throwable) : RuntimeException("Failed to publish a message to topic ${topic.fullName.value}: $problem, ${effect.description}", cause) {

    /** Why publishing failed, split by whether trying again can help. */
    sealed interface Problem {

        /** Trying the same message again can't succeed. */
        sealed interface Refused : Problem {

            /** The message is larger than the messaging system accepts. */
            data object TooLarge : Refused

            /** The message's value couldn't be encoded. */
            data object NotEncodable : Refused

            /** The topic doesn't exist. */
            data object MissingTopic : Refused

            /** The producer's schema isn't compatible with the topic's. */
            data object IncompatibleSchema : Refused

            /** The producer had been stopped before the message was sent. */
            data object ProducerClosed : Refused
        }

        /** The messaging system or the client couldn't take the message now; a later attempt may succeed. */
        sealed interface Unavailable : Problem {

            /** The client's memory for pending messages is full. */
            data object MemoryLimitFull : Unavailable

            /** The operation timed out. */
            data object Timeout : Unavailable

            /** The client couldn't reach the messaging system. */
            data object Connection : Unavailable

            /** The producer closed while the message was being sent. */
            data object ClosedWhileSending : Unavailable

            /** Any other failure; the cause says what. */
            data object Other : Unavailable
        }
    }

    /** Whether the message may have been published despite the failure. */
    sealed interface Effect {

        val description: String

        /** The message wasn't published. */
        data object NotPublished : Effect {
            override val description = "not published"
        }

        /** The failure came after the message was sent, so it may have been published. */
        data object MayHaveBeenPublished : Effect {
            override val description = "may have been published"
        }
    }

    companion object {

        /** Publishing to [topic] was refused for [reason]: never published. */
        fun refused(topic: Topic, reason: Problem.Refused, cause: Throwable) = MessagePublishingFailed(topic = topic, problem = reason, effect = Effect.NotPublished, cause = cause)

        /** The messaging system or the client couldn't take the message for [reason]; [effect] says whether it may have been published. */
        fun unavailable(topic: Topic, reason: Problem.Unavailable, effect: Effect, cause: Throwable) = MessagePublishingFailed(topic = topic, problem = reason, effect = effect, cause = cause)
    }
}
