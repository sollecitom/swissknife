package sollecitom.libs.swissknife.pulsar.utils

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.MessageId
import org.apache.pulsar.client.api.v5.PulsarClientBuilder
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.async.AsyncMessageBuilder
import java.net.URI

/** Sends this Pulsar message, suspending until the broker has it. */
suspend fun AsyncMessageBuilder<*>.produce(): MessageId = send().await()

/** Receives a single message from this Pulsar Stream consumer, suspending until one is available. */
suspend fun <VALUE> StreamConsumer<VALUE>.consume(): Message<VALUE> = async().receive().await()

/** Emits messages from this Pulsar Stream consumer as a [Flow], continuously receiving while the coroutine is active. */
val <VALUE> StreamConsumer<VALUE>.messages: Flow<Message<VALUE>>
    get() = flow {
        while (currentCoroutineContext().isActive) {
            val message = consume()
            emit(message)
        }
    }

/** The message's ID. */
val Message<*>.id: MessageId get() = id()

/** Sets the Pulsar broker service URL from a [URI]. */
fun PulsarClientBuilder.brokerURI(brokerURI: URI): PulsarClientBuilder = serviceUrl(brokerURI.toString())
