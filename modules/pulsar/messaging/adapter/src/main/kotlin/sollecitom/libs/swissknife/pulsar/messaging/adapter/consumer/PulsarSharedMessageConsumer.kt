package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.apache.pulsar.client.api.v5.QueueConsumer
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import sollecitom.libs.swissknife.core.domain.lifecycle.stopBlocking
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingEverything
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.InFlightCreation
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarClientUnsupported
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarStreamConsumerOptions
import sollecitom.libs.swissknife.pulsar.messaging.adapter.ReadinessAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.PulsarDecoding
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.MessageContextPropertiesSerde
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.PulsarReceivedMessage
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.LineageReading
import sollecitom.libs.swissknife.core.domain.text.OutsideText
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.segmentPosition
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The shared consumer, over one v5 Queue consumer per topic: unordered, and acknowledged one message at a time, so a skip acknowledges only itself. Decoding, lineage and the
 * skip rule are the ordered consumer's; it needs nothing from Pulsar's internals but reading where a message sits, and fails closed if it can't. A failure escaping a pump,
 * a fatal one included, closes it the same way, so `receive()` throws that failure, a waiting one included, and the caller's failure policy halts on a fatal one. A subscribe
 * still in flight when it stops or closes is closed once it completes, as the ordered consumer's is, and `stop()` waits for that, up to [creationCloseWait], as its last step.
 */
internal class PulsarSharedMessageConsumer<RAW, DECODED : Any, VALUE>(
    override val topics: Set<Topic>,
    override val name: Name,
    override val subscriptionName: Name,
    private val options: PulsarStreamConsumerOptions,
    private val creationCloseWait: Duration,
    private val newBuilder: (Topic) -> QueueConsumerBuilder<RAW>,
    private val decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>,
    private val read: (Message<RAW>, DECODED) -> VALUE,
    private val logEntries: LogEntries = LogEntries(),
) : ReadinessAwareMessageConsumer<VALUE> {

    private val health = ConsumerHealth(consumerName = name.value, handOverLimit = options.consumerHandOverLimit, topics = topics)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("pulsar-shared-consumer-${name.value}"))
    private val deliveries = Channel<Delivery>(Channel.RENDEZVOUS)
    private val lifecycle = Mutex()
    private var streams: List<TopicQueue> = emptyList()
    @Volatile private var closedWith: Throwable? = null
    @Volatile private var stopped = false

    override val readinessCheckName = Name("Pulsar shared consumer ${name.value}")
    override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult get() = { health.awaitFirstSubscribeOutcomes(); health.readiness }
    override val healthDetail: List<String> get() = health.detail

    // Starting a started consumer does nothing, as the v4 adapter's start() did; starting a stopped one is refused.
    override suspend fun start() {
        lifecycle.withLock {

            check(!stopped) { "Pulsar consumer '${name.value}' was stopped" }
            if (streams.isNotEmpty()) return
            streams = topics.map { topic -> TopicQueue(topic, newBuilder(topic)) }
            streams.forEach { stream -> scope.launch { closingOnFailure { stream.pump() } } }
        }
    }

    override suspend fun receive(): ReceivedMessage<VALUE> {

        while (true) {
            ensureRunning()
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
            health.stopped()
            awaitSubscribesClosed()
        }
    }

    override fun close() = stopBlocking()

    // The last step of stop(), so readiness and receive() already show it stopped while it waits, and a stop cancelled here has done every other step.
    private suspend fun awaitSubscribesClosed() {
        withTimeoutOrNull(creationCloseWait) { streams.forEach { it.awaitSubscribeClosed() } } ?: logger.warn { "Pulsar shared consumer '${name.value}' stopped with a subscribe still in flight after $creationCloseWait; what it subscribes is closed once it completes" }
    }

    private fun ensureRunning() {
        closedWith?.let { throw it }
        if (stopped) throw ClosedReceiveChannelException("Pulsar consumer '${name.value}' was stopped")
    }

    private fun failClosed(failure: PulsarClientUnsupported): Nothing {
        closeFailed(failure)
        throw failure
    }

    // Closes at once, without waiting: the pumps stop, the queue consumers close, readiness fails, and every receive(), the one waiting included, throws the same failure.
    // For a failure the consumer composed itself, whose message names what to fix in full, such as the broker settings a shared segment needs.
    private fun closeFailed(failure: Throwable) = closeFailed(failure, reason = failure.message ?: failure::class.java.name)

    private fun closeFailed(failure: Throwable, reason: String) {

        closedWith = failure
        health.closed(reason)
        logger.error(failure) { "Pulsar shared consumer '${name.value}' closes: $reason" }
        scope.cancel()
        streams.forEach { it.closeWithoutWaiting() }
        deliveries.close(failure)
    }

    // The top of each pump, where nothing above can handle a failure: one that escapes, a fatal one included, closes the consumer with it, so receive() throws it and the
    // caller halts on a fatal one, instead of the pump ending unseen and receive() waiting for good.
    // The failure's message may carry outside text, such as the broker's, so it's escaped and capped before it reaches readiness and the log.
    private suspend fun closingOnFailure(block: suspend () -> Unit) {
        suspendCatchingEverything(block).onFailure { failure -> closeFailed(failure, reason = OutsideText.forLogs(failure.message ?: failure::class.java.name)) }
    }

    private inner class TopicQueue(val topic: Topic, private val builder: QueueConsumerBuilder<RAW>) {

        @Volatile private var consumer: QueueConsumer<RAW>? = null
        private val subscribing = InFlightCreation<QueueConsumer<RAW>>(description = "Pulsar shared consumer '${name.value}' on topic ${topic.fullName.value}", logger = logger) { it.async().close() }

        suspend fun pump() {

            while (scope.isActive) {
                val subscribed = subscribe() ?: return
                receiveFrom(subscribed)
            }
        }

        private suspend fun subscribe(): QueueConsumer<RAW>? = subscribingUntilStopped(name.value, topic, health) { subscribing.created(builder::subscribeAsync) { consumer = it } }

        private suspend fun receiveFrom(subscribed: QueueConsumer<RAW>) {

            while (scope.isActive) {
                val received = suspendCatchingFailures { subscribed.async().receive().await() }
                received.onSuccess { deliveries.send(Delivery(this, it)) }
                val failure = received.exceptionOrNull() ?: continue
                if (!scope.isActive) return
                if (failure is PulsarClientException.AlreadyClosedException) return logger.warn { "Pulsar shared consumer '${name.value}' was closed on topic ${topic.fullName.value}; subscribing again" }
                logger.warn(failure) { "Pulsar shared consumer '${name.value}' failed to receive from topic ${topic.fullName.value}; receiving again" }
                delay(RECEIVE_RETRY_WAIT)
            }
        }

        suspend fun consume(message: Message<RAW>): ReceivedMessage<VALUE>? {

            val position = when (val reached = message.id().segmentPosition()) {
                is Reached.Applied -> reached.value
                is Reached.Refused -> failClosed(PulsarClientUnsupported("read where a received message sits", reached.cause))
            }
            val id = PulsarMessageId(topic = topic, segment = position.segment, ledger = position.ledger, entry = position.entry, batchIndex = position.batchIndex)
            val context = when (val lineage = MessageContextPropertiesSerde.lineage(message.properties())) {
                is LineageReading.Readable -> lineage.context
                is LineageReading.Unreadable -> return skip(message, id, "lineage ${lineage.row}: ${lineage.reason}")
            }
            return when (val decoding = decoded(message, id)) {
                is PulsarDecoding.Decoded -> PulsarReceivedMessage(id = id, message = message, decoded = decoding.raw, read = read, context = context, logEntry = logEntries.of(message, health), health = health) { acknowledge(message) }
                is PulsarDecoding.Undecodable -> skip(message, id, decoding.row.toString())
                is PulsarDecoding.Retry, is PulsarDecoding.Unmatched -> error("A decode that must be retried was handed over")
            }
        }

        private fun skip(message: Message<RAW>, id: PulsarMessageId, reason: String): Nothing? {

            logger.warn { "Skipped message $id with key ${message.key().orElse(null)?.let(OutsideText::forLogs)}: $reason" }
            acknowledge(message)
            return null
        }

        private fun acknowledge(message: Message<RAW>) {
            val current = consumer ?: return logger.warn { "Pulsar shared consumer '${name.value}' is subscribing again to topic ${topic.fullName.value}, so an acknowledgement waits for redelivery" }
            current.async().acknowledge(message.id())
        }

        private suspend fun decoded(message: Message<RAW>, id: PulsarMessageId): PulsarDecoding<DECODED> = decodingUntilSettled(message, id, options.decodeRetry, health, decode, running = scope.coroutineContext.job, ensureRunning = ::ensureRunning)

        suspend fun close() {

            subscribing.close()
            consumer?.let { subscribed -> suspendCatchingFailures { subscribed.async().close().await() }.onFailure { logger.warn(it) { "Failed to close Pulsar shared consumer '${name.value}' on topic ${topic.fullName.value}" } } }
        }

        suspend fun awaitSubscribeClosed() = subscribing.awaitClosed()

        fun closeWithoutWaiting() {

            subscribing.close()
            consumer?.async()?.close()
        }
    }

    private inner class Delivery(val stream: TopicQueue, val message: Message<RAW>)

    companion object : Loggable() {
        private val RECEIVE_RETRY_WAIT = 1.seconds
    }
}
