package sollecitom.libs.swissknife.messaging.domain.message.producer

import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/** Produces messages to a single topic. */
interface MessageProducer<in VALUE> : Startable, Stoppable, AutoCloseable {

    val name: Name
    val topic: Topic

    /** Publishes [message] and returns its ID. Throws [MessagePublishingFailed] when the messaging system fails it, saying whether trying again can help and whether it may have been published. */
    suspend fun produce(message: Message<VALUE>): Message.Id
}
