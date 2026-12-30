package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import sollecitom.libs.swissknife.core.domain.lifecycle.stopBlocking
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarClientUnsupported
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarStreamConsumerOptions
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.PulsarDecoding
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.MessageContextPropertiesSerde
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.PulsarReceivedMessage
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.LineageReading
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.OutsideText
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.messaging.internals.ConsumedPosition
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.SegmentPosition
import sollecitom.libs.swissknife.pulsar.messaging.internals.VectorAcknowledgement
import sollecitom.libs.swissknife.pulsar.messaging.internals.boundReceiveQueue
import sollecitom.libs.swissknife.pulsar.messaging.internals.consumedPosition
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import sollecitom.libs.swissknife.messaging.domain.message.Message as DomainMessage

/**
 * The ordered consumer, over one v5 Stream consumer per topic.
 *
 * Each topic gets a pump: a coroutine that subscribes, retrying until stopped, then receives in a loop and sends each raw message into one rendezvous channel. The pump never
 * decodes, skips or acknowledges. `receive()` takes the next message, drops an exact repeat, reads its lineage and decodes it, re-attempting a decode that must be retried, and
 * hands over only decoded messages with readable lineage; the others are skipped: logged, and acknowledged under the held-skip rule, so a skip never acknowledges a message
 * the caller hasn't acknowledged. Acknowledging a message acknowledges it and everything consumed before it from its topic, with a vector built from what was consumed.
 *
 * Fails closed: if the Pulsar client can't bound the receive queue or take the acknowledgement vector, `start()` fails with [PulsarClientUnsupported]; if a received message's
 * position can't be read, the consumer closes, fails readiness, and `receive()` throws it.
 */
internal class PulsarStreamMessageConsumer<RAW, DECODED : Any, VALUE>(
    override val topics: Set<Topic>,
    override val name: Name,
    override val subscriptionName: Name,
    handOverLimit: Duration,
    private val options: PulsarStreamConsumerOptions,
    private val newBuilder: (Topic) -> StreamConsumerBuilder<RAW>,
    private val decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>,
    private val read: (Message<RAW>, DECODED) -> VALUE,
    private val logEntries: LogEntries = LogEntries(),
) : ReadinessAwareMessageConsumer<VALUE> {

    private val health = ConsumerHealth(consumerName = name.value, handOverLimit = handOverLimit)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("pulsar-consumer-${name.value}"))
    private val deliveries = Channel<Delivery>(Channel.RENDEZVOUS)
    private val lifecycle = Mutex()
    private var streams: List<TopicStream> = emptyList()
    @Volatile private var closedWith: PulsarClientUnsupported? = null
    @Volatile private var stopped = false

    override val readinessCheckName = Name("Pulsar consumer ${name.value}")
    override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult get() = { health.readiness }
    override val healthDetail: List<String> get() = health.detail

    override suspend fun start() {
        lifecycle.withLock {

            check(streams.isEmpty()) { "Pulsar consumer '${name.value}' was already started" }
            check(!stopped) { "Pulsar consumer '${name.value}' was stopped" }
            val acknowledgement = VectorAcknowledgement.resolve().orUnsupported("acknowledge only what it has handed over")
            streams = topics.map { topic ->
                val builder = newBuilder(topic)
                builder.boundReceiveQueue(RECEIVE_QUEUE_SIZE).orUnsupported("bound its receive queue")
                TopicStream(topic, builder, acknowledgement)
            }
            streams.forEach { stream -> scope.launch { stream.pump() } }
        }
    }

    override suspend fun receive(): ReceivedMessage<VALUE> {

        while (true) {
            closedWith?.let { throw it }
            val delivery = deliveries.receive()
            delivery.stream.consume(delivery.message)?.let { return it }
        }
    }

    override suspend fun stop() {
        lifecycle.withLock {

            stopped = true
            scope.coroutineContext.job.cancelAndJoin()
            streams.forEach { it.close() }
            deliveries.close()
        }
    }

    override fun close() = stopBlocking()

    private fun <VALUE> Reached<VALUE>.orUnsupported(need: String): VALUE = when (this) {
        is Reached.Applied -> value
        is Reached.Refused -> throw PulsarClientUnsupported(need, cause).also { health.unsupported(it.message.orEmpty()) }
    }

    // Closes at once, without waiting: the pumps stop, the segment consumers close, readiness fails, and every receive() from now on throws the same failure.
    private fun closeUnsupported(failure: PulsarClientUnsupported) {

        closedWith = failure
        health.unsupported(failure.message.orEmpty())
        logger.error(failure) { "Pulsar consumer '${name.value}' closes: ${failure.message}" }
        scope.cancel()
        streams.forEach { it.closeWithoutWaiting() }
    }

    private fun failClosed(failure: PulsarClientUnsupported): Nothing {
        closeUnsupported(failure)
        throw failure
    }

    private inner class TopicStream(val topic: Topic, private val builder: StreamConsumerBuilder<RAW>, private val acknowledgement: VectorAcknowledgement) {

        @Volatile private var consumer: StreamConsumer<RAW>? = null
        private val bookkeeping = TopicAcknowledgements<ConsumedPosition>()
        private val consumed = HandedOverIds<SegmentPosition>()
        private val guard = Mutex()

        suspend fun pump() {

            while (scope.isActive) {
                val subscribed = subscribe() ?: return
                consumer = subscribed
                if (!acknowledgement.accepts(subscribed)) return closeUnsupported(PulsarClientUnsupported("acknowledge only what it has handed over", IllegalStateException("The subscribed Stream consumer is a ${subscribed.javaClass.name}, not the class whose acknowledgement was resolved")))
                receiveFrom(subscribed)
            }
        }

        private suspend fun subscribe(): StreamConsumer<RAW>? = subscribingUntilStopped(name.value, topic, health) { builder.subscribeAsync().await() }

        // The pump never decodes, skips or acknowledges: it only hands raw messages to receive().
        private suspend fun receiveFrom(subscribed: StreamConsumer<RAW>) {

            while (scope.isActive) {
                val received = suspendCatchingFailures { subscribed.async().receive().await() }
                received.onSuccess { deliveries.send(Delivery(this, it)) }
                val failure = received.exceptionOrNull() ?: continue
                if (!scope.isActive) return
                if (failure is PulsarClientException.AlreadyClosedException) return logger.warn { "Pulsar consumer '${name.value}' was closed on topic ${topic.fullName.value}; subscribing again" }
                logger.warn(failure) { "Pulsar consumer '${name.value}' failed to receive from topic ${topic.fullName.value}; receiving again" }
                delay(RECEIVE_RETRY_WAIT)
            }
        }

        suspend fun consume(message: Message<RAW>): ReceivedMessage<VALUE>? {

            val position = when (val reached = message.consumedPosition()) {
                is Reached.Applied -> reached.value
                is Reached.Refused -> failClosed(PulsarClientUnsupported("read where a received message sits", reached.cause))
            }
            val id = PulsarMessageId(topic = topic, segment = position.segment, ledger = position.position.ledger, entry = position.position.entry, batchIndex = position.position.batchIndex)
            val place = guard.withLock {
                if (!consumed.firstTime(position.segment, position.position)) return null.also { logger.debug { "Dropped a repeat of message $id" } }
                bookkeeping.consumed(position.segment, position)
            }
            val context = when (val lineage = MessageContextPropertiesSerde.lineage(message.properties())) {
                is LineageReading.Readable -> lineage.context
                is LineageReading.Unreadable -> return skip(message, id, place, "lineage ${lineage.row}: ${lineage.reason}")
            }
            return when (val decoding = decoded(message, id)) {
                is PulsarDecoding.Decoded -> handOver(message, id, place, decoding.raw, context)
                is PulsarDecoding.Undecodable -> skip(message, id, place, decoding.row.toString())
                is PulsarDecoding.Retry, is PulsarDecoding.Unmatched -> error("A decode that must be retried was handed over")
            }
        }

        private suspend fun handOver(message: Message<RAW>, id: PulsarMessageId, place: Consumed<ConsumedPosition>, decoded: DECODED, context: DomainMessage.Context): ReceivedMessage<VALUE> {

            guard.withLock { bookkeeping.handedOver(place) }
            return PulsarReceivedMessage(id = id, message = message, decoded = decoded, read = read, context = context, logEntry = logEntries.of(message, health)) { acknowledge(place) }
        }

        private suspend fun skip(message: Message<RAW>, id: PulsarMessageId, place: Consumed<ConsumedPosition>, reason: String): Nothing? {

            logger.warn { "Skipped message $id with key ${message.key().orElse(null)?.let(OutsideText::forLogs)}: $reason" }
            val now = guard.withLock { bookkeeping.skipped(place) }
            now?.let { send(it) }
            return null
        }

        private suspend fun acknowledge(place: Consumed<ConsumedPosition>) {

            val vectors = guard.withLock { bookkeeping.acknowledged(place) }
            vectors.forEach { send(it) }
        }

        private fun send(vector: List<ConsumedPosition>) {

            val current = consumer ?: return logger.warn { "Pulsar consumer '${name.value}' is subscribing again to topic ${topic.fullName.value}, so an acknowledgement waits for redelivery" }
            acknowledgement.acknowledge(current, vector)
        }

        private suspend fun decoded(message: Message<RAW>, id: PulsarMessageId): PulsarDecoding<DECODED> = decodingUntilSettled(message, id, options.decodeRetry, health, decode)

        suspend fun close() {
            consumer?.let { subscribed -> suspendCatchingFailures { subscribed.async().close().await() }.onFailure { logger.warn(it) { "Failed to close Pulsar consumer '${name.value}' on topic ${topic.fullName.value}" } } }
        }

        fun closeWithoutWaiting() {
            consumer?.async()?.close()
        }
    }

    /* A raw message one topic's pump received, for receive() to consume. */
    private inner class Delivery(val stream: TopicStream, val message: Message<RAW>)

    companion object : Loggable() {
        /** Each segment prefetches this many messages, and v5's buffer is sized from it, so the memory a topic consumer holds has a bound. Not a caller option: the bound depends on it. */
        const val RECEIVE_QUEUE_SIZE = 10
        private val RECEIVE_RETRY_WAIT = 1.seconds
    }
}
