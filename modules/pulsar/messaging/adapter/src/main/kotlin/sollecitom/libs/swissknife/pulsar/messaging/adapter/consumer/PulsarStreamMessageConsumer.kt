package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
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
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.pulsar.messaging.internals.AssignmentWatching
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
 * A message `receive()` has taken stays in flight until it's handed over or its skip is done: a `receive()` cancelled or failing midway leaves it there, recorded once, and the
 * next `receive()` resumes it before taking another, so nothing is acknowledged that wasn't handed over or skipped. `receive()` takes one caller at a time, as the in-flight
 * message is the consumer's own: a second caller waits for the first. An acknowledgement that fails to send records nothing, so acknowledging again sends it again.
 *
 * Fails closed: if the Pulsar client can't bound the receive queue or take the acknowledgement vector, `start()` fails with [PulsarClientUnsupported]; if a received message's
 * position can't be read, the consumer closes, fails readiness, and `receive()` throws it. A failure escaping one of its coroutines, a fatal one included, closes it the same way,
 * so `receive()` throws that failure, a waiting one included, and the caller's failure policy halts on a fatal one.
 *
 * Given [reportAssignment], it also reports each topic's partitions, its segments, as [PartitionAssignments] describes, through v5's internal assignment listener: if that can't
 * be resolved, `start()` fails with [PulsarClientUnsupported]; if it can't be installed or read once running, or a segment is held only in part, the consumer closes and fails
 * readiness, naming the cause.
 *
 * A subscribe still in flight when it stops or closes is closed once it completes, so it never holds a segment with nobody to close it; `stop()` waits for that, up to
 * [creationCloseWait], as its last step.
 */
internal class PulsarStreamMessageConsumer<RAW, DECODED : Any, VALUE>(
    override val topics: Set<Topic>,
    override val name: Name,
    override val subscriptionName: Name,
    private val options: PulsarStreamConsumerOptions,
    private val creationCloseWait: Duration,
    private val newBuilder: (Topic) -> StreamConsumerBuilder<RAW>,
    private val decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>,
    private val read: (Message<RAW>, DECODED) -> VALUE,
    private val logEntries: LogEntries = LogEntries(),
    private val reportAssignment: ((PartitionAssignmentChange) -> Unit)? = null,
) : ReadinessAwareMessageConsumer<VALUE> {

    private val health = ConsumerHealth(consumerName = name.value, handOverLimit = options.consumerHandOverLimit, topics = topics)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("pulsar-consumer-${name.value}"))
    // A message a receive() cancelled while taking it would lose becomes the one in flight, so the next receive() takes it: receive() takes from the channel only when nothing
    // is in flight. It also runs for the message a pump was sending when its scope is cancelled, and that can overwrite the slot; it happens only on stop or failure, after
    // which no receive() resumes the slot.
    private val deliveries = Channel<Delivery>(Channel.RENDEZVOUS, onUndeliveredElement = { inFlight = it })
    private val lifecycle = Mutex()
    private val receiving = Mutex()
    private var streams: List<TopicStream> = emptyList()
    @Volatile private var inFlight: Delivery? = null
    @Volatile private var closedWith: Throwable? = null
    @Volatile private var stopped = false

    override val readinessCheckName = Name("Pulsar consumer ${name.value}")
    override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult get() = { health.awaitFirstSubscribeOutcomes(); health.readiness }
    override val healthDetail: List<String> get() = health.detail

    // Starting a started consumer does nothing, as the v4 adapter's start() did; starting a stopped one is refused.
    override suspend fun start() {
        lifecycle.withLock {

            check(!stopped) { "Pulsar consumer '${name.value}' was stopped" }
            if (streams.isNotEmpty()) return
            val acknowledgement = VectorAcknowledgement.resolve().orUnsupported("acknowledge only what it has handed over")
            val watching = reportAssignment?.let { AssignmentWatching.resolve().orUnsupported(REPORT_ASSIGNMENTS) }
            streams = topics.map { topic ->
                val builder = newBuilder(topic)
                builder.boundReceiveQueue(options.receiveQueueSize).orUnsupported("bound its receive queue")
                TopicStream(topic, builder, acknowledgement, watching)
            }
            streams.forEach { stream -> scope.launch { closingOnFailure { stream.pump() } } }
            streams.forEach { stream -> stream.assignments?.let { assignments -> scope.launch { closingOnFailure { checkingReleases(assignments) } } } }
        }
    }

    // One caller at a time: the message in flight is the consumer's own, so two receive() calls would settle it twice.
    override suspend fun receive(): ReceivedMessage<VALUE> = receiving.withLock { nextHandedOver() }

    override suspend fun stop() {
        lifecycle.withLock {

            stopped = true
            scope.coroutineContext.job.cancelAndJoin()
            streams.forEach { it.close() }
            deliveries.close()
            streams.forEach { it.assignments?.stopped() }
            health.stopped()
            awaitSubscribesClosed()
        }
    }

    override fun close() = stopBlocking()

    // The last step of stop(), so readiness, receive() and the unassignments already show it stopped while it waits, and a stop cancelled here has done every other step.
    private suspend fun awaitSubscribesClosed() {
        withTimeoutOrNull(creationCloseWait) { streams.forEach { it.awaitSubscribeClosed() } } ?: logger.warn { "Pulsar consumer '${name.value}' stopped with a subscribe still in flight after $creationCloseWait; what it subscribes is closed once it completes" }
    }

    private suspend fun nextHandedOver(): ReceivedMessage<VALUE> {

        while (true) {
            ensureRunning()
            val delivery = inFlight ?: deliveries.receive().also { inFlight = it }
            val received = delivery.stream.consume(delivery)
            inFlight = null
            received?.let { return it }
        }
    }

    private fun ensureRunning() {
        closedWith?.let { throw it }
        if (stopped) throw ClosedReceiveChannelException("Pulsar consumer '${name.value}' was stopped")
    }

    private fun <VALUE> Reached<VALUE>.orUnsupported(need: String): VALUE = when (this) {
        is Reached.Applied -> value
        is Reached.Refused -> throw PulsarClientUnsupported(need, cause).also { health.closed(it.message.orEmpty()) }
    }

    // Closes at once, without waiting: the pumps stop, the segment consumers close, readiness fails, and every receive(), the one waiting included, throws the same failure.
    // For a failure the consumer composed itself, whose message names what to fix in full, such as the broker settings a shared segment needs.
    private fun closeFailed(failure: Throwable) = closeFailed(failure, reason = failure.message ?: failure::class.java.name)

    private fun closeFailed(failure: Throwable, reason: String) {

        closedWith = failure
        health.closed(reason)
        logger.error(failure) { "Pulsar consumer '${name.value}' closes: $reason" }
        scope.cancel()
        streams.forEach { it.closeWithoutWaiting() }
        deliveries.close(failure)
    }

    // The top of each of the consumer's coroutines, where nothing above can handle a failure: one that escapes, a fatal one included, closes the consumer with it, so receive()
    // throws it and the caller halts on a fatal one, instead of the coroutine ending unseen and receive() waiting for good.
    // The failure's message may carry outside text, such as the broker's, so it's escaped and capped before it reaches readiness and the log.
    private suspend fun closingOnFailure(block: suspend () -> Unit) {
        suspendCatchingEverything(block).onFailure { failure -> closeFailed(failure, reason = OutsideText.forLogs(failure.message ?: failure::class.java.name)) }
    }

    private suspend fun checkingReleases(assignments: PartitionAssignments) {
        while (scope.isActive) {
            delay(RELEASE_CHECK_INTERVAL)
            assignments.check()
        }
    }

    private fun failClosed(failure: RuntimeException): Nothing {
        closeFailed(failure)
        throw failure
    }

    private inner class TopicStream(val topic: Topic, private val builder: StreamConsumerBuilder<RAW>, private val acknowledgement: VectorAcknowledgement, private val watching: AssignmentWatching?) {

        val assignments: PartitionAssignments? = reportAssignment?.let { report -> PartitionAssignments(topic, name.value, emit = report, fail = ::closeFailed) }
        @Volatile private var consumer: StreamConsumer<RAW>? = null
        private val subscribing = InFlightCreation<StreamConsumer<RAW>>(description = "Pulsar consumer '${name.value}' on topic ${topic.fullName.value}", logger = logger) { it.async().close() }
        private val bookkeeping = TopicAcknowledgements<ConsumedPosition>()
        private val consumed = HandedOverIds<SegmentPosition>(idsPerSegment = HandedOverIds.idsPerSegmentFor(options.receiveQueueSize))
        private val guard = Mutex()

        suspend fun pump() {

            while (scope.isActive) {
                val subscribed = subscribe() ?: return
                if (!acknowledgement.accepts(subscribed)) return closeFailed(PulsarClientUnsupported("acknowledge only what it has handed over", IllegalStateException("The subscribed Stream consumer is a ${subscribed.javaClass.name}, not the class whose acknowledgement was resolved")))
                if (!watchAssignments(subscribed)) return
                receiveFrom(subscribed)
            }
        }

        // Installs the assignment report on a new subscription, before anything is received from it; false when it can't, and the consumer has closed.
        private fun watchAssignments(subscribed: StreamConsumer<RAW>): Boolean {

            val assignments = assignments ?: return true
            val watching = watching ?: return true
            return when (val installed = watching.install(subscribed, changed = assignments::changed, broken = { closeFailed(PulsarClientUnsupported(REPORT_ASSIGNMENTS, it)) })) {
                is Reached.Applied -> true.also { assignments.watching(installed.value) }
                is Reached.Refused -> false.also { closeFailed(PulsarClientUnsupported(REPORT_ASSIGNMENTS, installed.cause)) }
            }
        }

        private suspend fun subscribe(): StreamConsumer<RAW>? = subscribingUntilStopped(name.value, topic, health) { subscribing.created(builder::subscribeAsync) { consumer = it } }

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

        // Admits the message once, recording it for dedup and acknowledgement, then settles it: hands it over, or skips it. Resumed from the settling if a receive() stopped there.
        suspend fun consume(delivery: Delivery): ReceivedMessage<VALUE>? {

            val admitted = delivery.admitted ?: admit(delivery.message)?.also { delivery.admitted = it } ?: return null
            val (id, place) = admitted
            val message = delivery.message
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

        private suspend fun admit(message: Message<RAW>): Admitted? {

            val position = when (val reached = message.consumedPosition()) {
                is Reached.Applied -> reached.value
                is Reached.Refused -> failClosed(PulsarClientUnsupported("read where a received message sits", reached.cause))
            }
            val id = PulsarMessageId(topic = topic, segment = position.segment, ledger = position.position.ledger, entry = position.position.entry, batchIndex = position.position.batchIndex)
            return guard.withLock {
                if (consumed.firstTime(position.segment, position.position)) Admitted(id, bookkeeping.consumed(position.segment, position)) else null.also { logger.debug { "Dropped a repeat of message $id" } }
            }
        }

        private suspend fun handOver(message: Message<RAW>, id: PulsarMessageId, place: Consumed<ConsumedPosition>, decoded: DECODED, context: DomainMessage.Context): ReceivedMessage<VALUE> {

            val received = PulsarReceivedMessage(id = id, message = message, decoded = decoded, read = read, context = context, logEntry = logEntries.of(message, health), health = health) { acknowledge(place) }
            ensureRunning()
            guard.withLock { bookkeeping.handedOver(place) }
            // The last step: decided under the lock stop() unassigns through, and nothing waits after it, so nothing is handed over after its partition was unassigned. Throws
            // once the consumer stopped or failed; the message stays in flight, and the bookkeeping holding it only keeps acknowledgements back on a consumer that's done.
            assignments?.handingOver(id.segment, place.sequence)
            return received
        }

        private suspend fun skip(message: Message<RAW>, id: PulsarMessageId, place: Consumed<ConsumedPosition>, reason: String): Nothing? {

            logger.warn { "Skipped message $id with key ${message.key().orElse(null)?.let(OutsideText::forLogs)}: $reason" }
            guard.withLock {
                val now = bookkeeping.skipped(place) ?: return null
                send(now)
                bookkeeping.skipSent(place)
            }
            return null
        }

        // Recorded only once every vector is sent, so an acknowledgement that fails can be made again.
        private suspend fun acknowledge(place: Consumed<ConsumedPosition>) {
            guard.withLock {
                val plan = bookkeeping.acknowledging(place)
                plan.vectors.forEach { send(it) }
                bookkeeping.acknowledged(plan)
            }
            assignments?.acknowledged(place.sequence)
        }

        private fun send(vector: List<ConsumedPosition>) {

            val current = consumer ?: return logger.warn { "Pulsar consumer '${name.value}' is subscribing again to topic ${topic.fullName.value}, so an acknowledgement waits for redelivery" }
            acknowledgement.acknowledge(current, vector)
        }

        private suspend fun decoded(message: Message<RAW>, id: PulsarMessageId): PulsarDecoding<DECODED> = decodingUntilSettled(message, id, options.decodeRetry, health, decode, running = scope.coroutineContext.job, ensureRunning = ::ensureRunning)

        suspend fun close() {

            subscribing.close()
            consumer?.let { subscribed -> suspendCatchingFailures { subscribed.async().close().await() }.onFailure { logger.warn(it) { "Failed to close Pulsar consumer '${name.value}' on topic ${topic.fullName.value}" } } }
        }

        suspend fun awaitSubscribeClosed() = subscribing.awaitClosed()

        fun closeWithoutWaiting() {

            subscribing.close()
            consumer?.async()?.close()
        }
    }

    /* A raw message one topic's pump received, for receive() to consume, and what admitting it recorded, once it's admitted. */
    private inner class Delivery(val stream: TopicStream, val message: Message<RAW>) {
        var admitted: Admitted? = null
    }

    private data class Admitted(val id: PulsarMessageId, val place: Consumed<ConsumedPosition>)

    companion object : Loggable() {
        private val RECEIVE_RETRY_WAIT = 1.seconds
        private val RELEASE_CHECK_INTERVAL = 1.seconds
        private const val REPORT_ASSIGNMENTS = "report partition assignment changes"
    }
}
