package sollecitom.libs.swissknife.messaging.domain.message.consumer

import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

/**
 * Consumes messages from one or more topics, ordered per partition unless the consumer says otherwise (a shared consumer, which trades order for spreading load, says so), and
 * at least once: each partition's messages come in the order they were written, and a message may come again, after a restart or a partition moving to another consumer, until
 * it's acknowledged. Call [receive] to get the next message. Acknowledging a received message may also
 * acknowledge every message received before it from the same topic (see [ReceivedMessage.acknowledge]), so acknowledge a message only once you're done with every earlier one.
 */
interface MessageConsumer<out VALUE> : Startable, Stoppable, AutoCloseable {

    val name: Name
    val subscriptionName: Name
    val topics: Set<Topic>

    suspend fun receive(): ReceivedMessage<VALUE>
}

/** Exposes this consumer as an infinite [Flow] of received messages. */
val <VALUE> MessageConsumer<VALUE>.messages: Flow<ReceivedMessage<VALUE>>
    get() = flow {
        while (currentCoroutineContext().isActive) {
            val message = receive()
            emit(message)
        }
    }

