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
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem.Refused
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultProducerCustomization
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName
import kotlin.time.Duration
import kotlin.time.TimeSource

/**
 * The producer [newMessageProducer] makes. A creation still in flight when its caller is cancelled stays the producer's own: the next call takes it over while it's younger than
 * [creationCloseWait] by [timeSource], or starts a new one, and `stop()` closes what it makes, waiting up to [creationCloseWait].
 */
internal class PulsarMessageProducer<VALUE>(override val name: Name, override val topic: Topic, private val producerBuilder: ProducerBuilder<VALUE>, private val creationCloseWait: Duration, timeSource: TimeSource) : MessageProducer<VALUE> {

    private val creationLock = Mutex()
    private val inFlight = InFlightCreation<Producer<VALUE>>(description = "Pulsar producer '${name.value}' on topic ${topic.fullName.value}", logger = logger, takeOverWithin = creationCloseWait, timeSource = timeSource) { it.async().close() }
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
        creationLock.withLock {
            inFlight.close()
            producer?.async()?.close()?.await()
        }
        awaitCreationsClosed(listOf(inFlight), within = creationCloseWait, logger = logger, owner = "Pulsar producer '${name.value}'")
    }

    override fun close() = stopBlocking()

    private suspend fun producer(): Producer<VALUE> = producer ?: creationLock.withLock {
        producer ?: run {
            if (stopped) throw stoppedFailure()
            inFlight.created(create = { producerBuilder.producerName(name.value).topic(topic.clientTopicName()).createAsync() }) { producer = it }
        }
    }

    private fun stoppedFailure() = MessagePublishingFailed.refused(topic, Refused.ProducerClosed, IllegalStateException("Producer '${name.value}' was stopped"))

    // Pulsar's failures, our schemas' refusals, which v5 passes on as the schema threw them, and Pulsar's own size refusal, which can arrive as v4's exception unwrapped; any other
    // exception is a bug, and passes through as itself, as does any error. Under the failure policy, the caller's own cancellation passes on as itself too.
    private suspend inline fun <RESULT> translatingFailures(classify: (Topic, Exception) -> MessagePublishingFailed, crossinline action: suspend () -> RESULT): RESULT =
        suspendCatchingFailures { action() }.exceptionsOnly().getOrElse { failure ->
            failure as Exception
            throw if (failure.isPublishingFailure()) classify(topic, failure) else failure
        }

    private fun Exception.isPublishingFailure() = this is PulsarClientException || this is ValueEncodingFailed || this is ValueTooLarge || PulsarPublishingFailures.isPulsarSizeRefusal(this)

    private companion object : Loggable()
}

/**
 * A producer of [schema]'s values on [topic], named [name]. Its schema refuses a value that encodes to more than this client's message size limit, read from the client now, so
 * whatever it writes, a consumer of this client accepts. It fails a send at once when the client's memory limit is full, as `MessagePublishingFailed`, rather than blocking it;
 * [customize] runs after that, and may change it. Refuses a client built without a message size limit: build it with `PulsarClientConfiguration.newClient`. Throws
 * [PulsarClientUnsupported] if the limit can't be read from the Pulsar client in use.
 */
fun <VALUE> PulsarClient.newMessageProducer(name: Name, topic: Topic, schema: Schema<VALUE>, customize: ProducerBuilder<VALUE>.() -> ProducerBuilder<VALUE> = { defaultProducerCustomization() }): MessageProducer<VALUE> {

    val limit = requiredMessageSizeLimit()
    val creationCloseWait = creationCloseWait()
    return PulsarMessageProducer(name, topic, newProducer(SizeLimitedSchema(schema, limit)).blockIfQueueFull(false).customize(), creationCloseWait, TimeSource.Monotonic)
}
