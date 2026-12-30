package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.single
import assertk.assertions.startsWith
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/* The busy and duplicate-name readiness rules: a subscribe refused as busy never fails readiness, however long it lasts, and past the hand-over limit it warns once. */
@TestInstance(PER_CLASS)
class ConsumerHealthTests {

    private val topic = Topic.scalable(Name("orders"))

    @Test
    fun `the readiness wait ends once every topic's first subscribe attempt has an outcome`() = test {

        val other = Topic.scalable(Name("payments"))
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = setOf(topic, other))

        health.subscribed(topic)
        val whileOneIsPending = withTimeoutOrNull(200.milliseconds) { health.awaitFirstSubscribeOutcomes(); true }
        health.subscribeFailed(other, busy())
        val onceBothHaveOne = withTimeoutOrNull(5.seconds) { health.awaitFirstSubscribeOutcomes(); true }

        assertThat(whileOneIsPending).isNull()
        assertThat(onceBothHaveOne).isEqualTo(true)
    }

    @Test
    fun `the readiness wait ends when the consumer stops before any subscribe attempt has an outcome`() = test {

        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = setOf(topic))

        health.stopped()
        val waited = withTimeoutOrNull(5.seconds) { health.awaitFirstSubscribeOutcomes(); true }

        assertThat(waited).isEqualTo(true)
    }

    @Test
    fun `a busy subscribe below the hand-over limit stays ready, and says it's retrying`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)

        val warned = health.subscribeFailed(topic, busy())

        assertThat(warned).isFalse()
        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
        assertThat(health.detail).single().startsWith("subscribing to topic ${topic.fullName.value} failed, retrying")
    }

    // Two live instances sharing a name: the second's subscribe is refused as busy for as long as the first runs.
    @Test
    fun `a busy subscribe past the hand-over limit warns once, naming a shared name as a cause, and stays ready`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)
        health.subscribeFailed(topic, busy())

        time += 3.minutes
        val warnedPastTheLimit = health.subscribeFailed(topic, busy())
        time += 1.minutes
        val warnedAgain = health.subscribeFailed(topic, busy())

        assertThat(warnedPastTheLimit).isTrue()
        assertThat(warnedAgain).isFalse()
        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
        assertThat(health.detail).containsExactly("busy for 4 minutes on topic ${topic.fullName.value}: another consumer holds the segment, or two live instances share the name '$CONSUMER'")
    }

    // An old instance stuck on a message keeps the segment for as long as it's stuck; failing readiness would stop the instance carrying the fix from rolling out.
    @Test
    fun `a subscribe refused as busy for hours still never fails readiness`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)
        health.subscribeFailed(topic, busy())

        time += 5.hours
        health.subscribeFailed(topic, busy())

        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `a consumer assignment refusal counts as busy`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)
        health.subscribeFailed(topic, RuntimeException("subscribe failed", ConsumerAssignException()))

        time += 3.minutes
        val warned = health.subscribeFailed(topic, RuntimeException("subscribe failed", ConsumerAssignException()))

        assertThat(warned).isTrue()
        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `a failure of another kind ends the busy streak, so the limit counts again from the next busy refusal`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)
        health.subscribeFailed(topic, busy())
        time += 90.seconds
        health.subscribeFailed(topic, PulsarClientException.TimeoutException("timed out"))
        health.subscribeFailed(topic, busy())

        time += 90.seconds
        val warned = health.subscribeFailed(topic, busy())

        assertThat(warned).isFalse()
    }

    @Test
    fun `subscribing at last clears what was retried`() {

        val time = TestTimeSource()
        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet(), timeSource = time)
        health.subscribeFailed(topic, busy())
        time += 3.minutes
        health.subscribeFailed(topic, busy())

        health.subscribed(topic)

        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
        assertThat(health.detail).isEmpty()
    }

    @Test
    fun `a message a processor keeps retrying shows in the detail, escaped, and readiness stays green until processing ends`() {

        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet())
        val message = PulsarMessageId(topic = topic, segment = 0, ledger = 7, entry = 3, batchIndex = -1)

        health.processingRetrying(message, ConsumerHealth.Step.Processing, IllegalStateException("no handler deployed\nfor v2"), attempt = 3, retryingIn = 4.seconds)
        val whileRetrying = health.detail

        health.processingEnded(message)

        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Passed)
        assertThat(whileRetrying).single().all {
            startsWith("retrying the processing of message ${message.stringRepresentation} in 4s (attempt 3 failed)")
            contains("no handler deployed\\u000afor v2")
        }
        assertThat(health.detail).isEmpty()
    }

    @Test
    fun `an acknowledgement a processor retries says so, and stopping clears every retry`() {

        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = emptySet())
        val message = PulsarMessageId(topic = topic, segment = 0, ledger = 7, entry = 3, batchIndex = -1)

        health.processingRetrying(message, ConsumerHealth.Step.Acknowledgement, IllegalStateException("the broker rejected it"), attempt = 1, retryingIn = 1.seconds)
        val whileRetrying = health.detail

        health.stopped()

        assertThat(whileRetrying).single().startsWith("retrying the acknowledgement of message ${message.stringRepresentation}")
        assertThat(health.detail).isEmpty()
    }

    @Test
    fun `a stopped consumer isn't ready, as it consumes nothing any more`() {

        val health = ConsumerHealth(consumerName = CONSUMER, handOverLimit = 2.minutes, topics = setOf(topic))
        health.subscribed(topic)
        val whileRunning = health.readiness

        health.stopped()

        assertThat(whileRunning).isEqualTo(ReadinessCheckResult.Passed)
        assertThat(health.readiness).isEqualTo(ReadinessCheckResult.Failed("consumer '$CONSUMER' was stopped"))
    }

    private fun busy() = PulsarClientException.ConsumerBusyException("Exclusive consumer is already connected")

    /* Named as Pulsar's own, which the adapter matches by its simple name. */
    private class ConsumerAssignException : RuntimeException("the segment is assigned to another consumer")

    private companion object {
        const val CONSUMER = "orders.consumer.node-1"
    }
}
