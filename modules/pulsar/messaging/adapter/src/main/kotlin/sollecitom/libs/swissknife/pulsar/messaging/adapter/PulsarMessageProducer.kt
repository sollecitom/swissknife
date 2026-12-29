package sollecitom.libs.swissknife.pulsar.messaging.adapter

import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.pulsar.client.api.v5.Producer
import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.apache.pulsar.client.api.v5.schema.Schema
import sollecitom.libs.swissknife.core.domain.lifecycle.stopBlocking
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultProducerCustomization
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.messageSizeLimit
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName

private class PulsarMessageProducer<VALUE>(override val name: Name, override val topic: Topic, private val producerBuilder: ProducerBuilder<VALUE>) : MessageProducer<VALUE> {

    private val creation = Mutex()
    @Volatile private var producer: Producer<VALUE>? = null
    @Volatile private var stopped = false

    override suspend fun produce(message: Message<VALUE>): Message.Id {

        if (stopped) throw stoppedFailure()
        val producer = translatingFailures(PulsarPublishingFailures::ofCreation) { producer() }
        return translatingFailures(PulsarPublishingFailures::ofSend) { producer.produce(message) }
    }

    override suspend fun start() {
        translatingFailures(PulsarPublishingFailures::ofCreation) { producer() }
    }

    override suspend fun stop() {
        stopped = true
        creation.withLock { producer?.async()?.close()?.await() }
    }

    override fun close() = stopBlocking()

    private suspend fun producer(): Producer<VALUE> = producer ?: creation.withLock {
        producer ?: run {
            if (stopped) throw stoppedFailure()
            producerBuilder.producerName(name.value).topic(topic.clientTopicName()).createAsync().await().also { producer = it }
        }
    }

    private fun stoppedFailure() = MessagePublishingFailed.refused(topic, Refused.ProducerClosed, IllegalStateException("Producer '${name.value}' was stopped"))

    // Pulsar's failures, and our schemas' refusals, which v5 passes on as the schema threw them; anything else is a bug, and passes through as itself.
    private inline fun <RESULT> translatingFailures(classify: (Topic, Exception) -> MessagePublishingFailed, action: () -> RESULT): RESULT = try {
        action()
    } catch (failure: PulsarClientException) {
        throw classify(topic, failure)
    } catch (failure: ValueEncodingFailed) {
        throw classify(topic, failure)
    } catch (failure: ValueTooLarge) {
        throw classify(topic, failure)
    }
}

/**
 * A producer of [schema]'s values on [topic], named [name]. Its schema refuses a value that encodes to more than this client's message size limit, read from the client now, so
 * whatever it writes, a consumer of this client accepts. It fails a send at once when the client's memory limit is full, as `MessagePublishingFailed`, rather than blocking it;
 * [customize] runs after that, and may change it. Refuses a client built without a message size limit: build it with `PulsarClientConfiguration.newClient`. Throws
 * [PulsarClientUnsupported] if the limit can't be read from the Pulsar client in use.
 */
fun <VALUE> PulsarClient.newMessageProducer(name: Name, topic: Topic, schema: Schema<VALUE>, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> {

    val limit = when (val reached = messageSizeLimit()) {
        is Reached.Applied -> requireNotNull(reached.value) { "This Pulsar client has no message size limit, so its producers can't keep to what its consumers accept: build it with PulsarClientConfiguration.newClient, or set maxMessageUncompressedSize" }
        is Reached.Refused -> throw PulsarClientUnsupported("read its message size limit", reached.cause)
    }
    return PulsarMessageProducer(name, topic, newProducer(SizeLimitedSchema(schema, limit)).blockIfQueueFull(false).customize())
}
