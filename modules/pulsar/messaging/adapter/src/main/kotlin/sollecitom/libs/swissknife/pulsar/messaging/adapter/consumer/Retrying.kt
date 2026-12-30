package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.Message
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.DecodeRetry
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.PulsarDecoding
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/*
 * Subscribes with [subscribe], retrying with capped exponential backoff until the caller is cancelled. A failed or timed-out subscribe fails for good in v5, and a refusal as busy
 * can last as long as an old instance holds a stuck message, so start() never fails for it: a fix can roll out while a message is stuck. Each attempt goes through the failure
 * policy, so a fatal failure escapes, closing the consumer with it, and a stop ends the loop. Null once cancelled.
 */
internal suspend fun <CONSUMER> subscribingUntilStopped(consumerName: String, topic: Topic, health: ConsumerHealth, subscribe: suspend () -> CONSUMER): CONSUMER? {

    var wait = FIRST_SUBSCRIBE_WAIT
    while (currentCoroutineContext().isActive) {
        val attempt = suspendCatchingFailures { subscribe() }
        attempt.onSuccess { health.subscribed(topic); return it }
        val failure = attempt.exceptionOrNull() ?: continue
        if (health.subscribeFailed(topic, failure)) Retrying.logger.warn { "Pulsar consumer '$consumerName' is busy past its hand-over limit on topic ${topic.fullName.value}: another consumer holds the segment, or two live instances share its name" }
        Retrying.logger.info { "Pulsar consumer '$consumerName' failed to subscribe to topic ${topic.fullName.value}, retrying in $wait: $failure" }
        delay(wait)
        wait = (wait * 2).coerceAtMost(MAX_SUBSCRIBE_WAIT)
    }
    return null
}

/*
 * Decodes [message], re-attempting a decode that must be retried, waiting by [retry] between attempts, so receive() only ever hands over decoded messages. The wait is a
 * suspension, so it stops on the caller's cancellation, and it ends early once the consumer's [running] job ends; before each attempt [ensureRunning] throws if the consumer
 * was stopped or closed, so a stop ends the retrying. Each failed attempt is logged, an unmatched one as an error, and shown in the consumer's health detail.
 */
internal suspend fun <RAW, DECODED : Any> decodingUntilSettled(message: Message<RAW>, id: PulsarMessageId, retry: DecodeRetry, health: ConsumerHealth, decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>, running: Job, ensureRunning: () -> Unit): PulsarDecoding<DECODED> {

    val since = TimeSource.Monotonic.markNow()
    var failedAttempts = 0
    while (true) {
        ensureRunning()
        when (val decoding = decode(message)) {
            is PulsarDecoding.Decoded, is PulsarDecoding.Undecodable -> return decoding.also { if (failedAttempts > 0) health.decodeSettled(id.topic) }
            is PulsarDecoding.Retry -> {
                Retrying.logger.warn(decoding.failure) { "Decoding message $id must be retried: ${decoding.row}" }
                health.decodeRetrying(id.topic, "retrying the decode of message $id for ${since.elapsedNow().inWholeSeconds}s: ${decoding.row}")
            }
            is PulsarDecoding.Unmatched -> {
                Retrying.logger.error(decoding.failure) { "Decoding message $id failed in a way the decoding table doesn't name; retrying" }
                health.decodeRetrying(id.topic, "unclassified decode failure of message $id for ${since.elapsedNow().inWholeSeconds}s: ${decoding.failure::class.java.name}")
            }
        }
        failedAttempts++
        withTimeoutOrNull(retry.delayAfter(failedAttempts)) { running.join() }
    }
}

internal object Retrying : Loggable()

private val FIRST_SUBSCRIBE_WAIT = 100.milliseconds
private val MAX_SUBSCRIBE_WAIT = 30.seconds
