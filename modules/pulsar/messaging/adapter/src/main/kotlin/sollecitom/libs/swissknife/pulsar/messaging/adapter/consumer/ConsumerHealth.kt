package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitAll

import org.apache.pulsar.client.api.v5.PulsarClientException
import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.core.domain.text.OutsideText
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * What a consumer reports about itself: whether it's ready, and what it's retrying or warning about. Readiness fails only for what no retry can fix, and once the consumer has
 * stopped; everything retried stays
 * ready, and is a line of detail. Thread-safe.
 */
internal class ConsumerHealth(private val consumerName: String, private val handOverLimit: Duration, topics: Set<Topic>, private val timeSource: TimeSource = TimeSource.Monotonic) {

    @Volatile private var closedFor: String? = null
    private val subscribing = ConcurrentHashMap<Topic, SubscribeTrouble>()
    private val decoding = ConcurrentHashMap<Topic, String>()
    private val processing = ConcurrentHashMap<Message.Id, String>()
    @Volatile private var logEntriesLost: String? = null
    @Volatile private var hasStopped = false
    // Each topic's first subscribe attempt, settled once it has an outcome, or the consumer closed or stopped: a readiness check waits for them, so one right after start()
    // reports what the broker said, as v4's start() did by awaiting its subscribe, instead of nothing yet.
    private val firstSubscribeOutcomes = topics.associateWith { CompletableDeferred<Unit>() }

    val readiness: ReadinessCheckResult
        get() {
            closedFor?.let { return ReadinessCheckResult.Failed(it) }
            if (hasStopped) return ReadinessCheckResult.Failed("consumer '$consumerName' was stopped")
            val refused = subscribing.values.firstNotNullOfOrNull { it.refusal } ?: return ReadinessCheckResult.Passed
            return ReadinessCheckResult.Failed(refused)
        }

    /** Waits until each topic's first subscribe attempt has an outcome, or the consumer closed or stopped; a caller bounds the wait. */
    suspend fun awaitFirstSubscribeOutcomes() {
        firstSubscribeOutcomes.values.awaitAll()
    }

    val detail: List<String> get() = listOfNotNull(closedFor) + subscribing.values.map { it.describe() } + decoding.values + processing.values + listOfNotNull(logEntriesLost)

    /** The consumer closed, for [reason], which no retry can fix: the Pulsar client can't give it what it needs, or the broker breaks a promise it makes. It fails readiness for good. */
    fun closed(reason: String) {
        closedFor = reason
        firstSubscribeOutcomes.values.forEach { it.complete(Unit) }
    }

    /** A subscribe attempt on [topic] failed with [failure]; true when it has just passed the hand-over limit while busy, which the caller warns about once. */
    fun subscribeFailed(topic: Topic, failure: Throwable): Boolean {

        val previous = subscribing[topic]
        val busySince = if (failure.isBusy()) previous?.busySince ?: timeSource.markNow() else null
        val trouble = SubscribeTrouble(topic, failure, busySince, warned = busySince != null && previous?.warned == true)
        val crossedLimit = busySince != null && busySince.elapsedNow() > handOverLimit && !trouble.warned
        subscribing[topic] = if (crossedLimit) trouble.copyWarned() else trouble
        firstSubscribeOutcomes[topic]?.complete(Unit)
        return crossedLimit
    }

    fun subscribed(topic: Topic) {
        subscribing.remove(topic)
        firstSubscribeOutcomes[topic]?.complete(Unit)
    }

    fun decodeRetrying(topic: Topic, line: String) {
        decoding[topic] = line
    }

    fun decodeSettled(topic: Topic) {
        decoding.remove(topic)
    }

    /** A processor failed on [step] of the message [id] for the [attempt]th time, with [failure], and tries it again in [retryingIn]: a line of detail, never a readiness failure. */
    fun processingRetrying(id: Message.Id, step: Step, failure: Throwable, attempt: Int, retryingIn: Duration) {
        processing[id] = "retrying the ${step.described} of message ${id.stringRepresentation} in $retryingIn (attempt $attempt failed): ${OutsideText.forLogs(failure.description())}"
    }

    fun processingEnded(id: Message.Id) {
        processing.remove(id)
    }

    /** The consumer stopped: it fails readiness, as it consumes nothing any more, and no processor is retrying any of its messages, whether or not it said so. */
    fun stopped() {
        hasStopped = true
        processing.clear()
        firstSubscribeOutcomes.values.forEach { it.complete(Unit) }
    }

    /** What a processor was doing with a message when it failed. */
    enum class Step(val described: String) {
        Processing("processing"),
        Acknowledgement("acknowledgement"),
    }

    fun logEntriesLost(reason: String) {
        logEntriesLost = reason
    }

    private inner class SubscribeTrouble(val topic: Topic, val failure: Throwable, val busySince: TimeMark?, val warned: Boolean) {

        // Only refusals no retry can fix fail readiness; the subscribe still retries, in case the topic is created or the setting changed.
        val refusal: String? = when {
            failure is PulsarClientException.NotFoundException -> "topic ${topic.fullName.value} does not exist; scalable topics must be created before use"
            failure is PulsarClientException.AuthorizationException || failure is PulsarClientException.AuthenticationException -> "consumer '$consumerName' isn't authorised to subscribe to topic ${topic.fullName.value}"
            failure.chain().any { it.message?.contains(SCALABLE_TOPICS_DISABLED) == true } -> "the broker doesn't serve scalable topics: it runs with scalableTopicsEnabled=false"
            else -> null
        }

        fun copyWarned() = SubscribeTrouble(topic, failure, busySince, warned = true)

        fun describe(): String = refusal ?: busySince?.takeIf { warned }?.let { "busy for ${it.elapsedNow().inWholeMinutes} minutes on topic ${topic.fullName.value}: another consumer holds the segment, or two live instances share the name '$consumerName'" }
            ?: "subscribing to topic ${topic.fullName.value} failed, retrying: ${failure::class.java.simpleName}"
    }

    private fun Throwable.isBusy() = this is PulsarClientException.ConsumerBusyException || chain().any { it.javaClass.simpleName == CONSUMER_ASSIGN_EXCEPTION }

    private fun Throwable.chain() = generateSequence(this) { it.cause }.take(MAX_CAUSES)

    private companion object {
        const val SCALABLE_TOPICS_DISABLED = "does not support scalable topics"
        const val CONSUMER_ASSIGN_EXCEPTION = "ConsumerAssignException"
        const val MAX_CAUSES = 16
    }
}
