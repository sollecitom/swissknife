package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.Producer
import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.QueueConsumer
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.api.v5.async.AsyncProducer
import org.apache.pulsar.client.api.v5.async.AsyncQueueConsumer
import org.apache.pulsar.client.api.v5.async.AsyncStreamConsumer
import org.apache.pulsar.client.impl.conf.ConsumerConfigurationData
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarSharedMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarStreamMessageConsumer
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

/*
 * What a consumer's subscribe or a producer's creation makes after whoever waited for it stopped waiting is closed, so it never holds a segment or a name with nobody to close it,
 * and stop() waits for that close. Pulsar's builders are stood in for, so each creation completes exactly when a test says, and what it makes records its close.
 */
@TestInstance(PER_CLASS)
class CreationAfterStopTests {

    private val topic = Topic.scalable(Name("orders"))

    @Nested
    inner class OrderedConsumer {

        @Test
        suspend fun `completing a subscribe after its consumer stopped`() {

            val subscribes = HeldCreations.ofStreamConsumer()
            val consumer = orderedConsumer(subscribes, creationCloseWait = NO_CLOSE_WAIT)
            consumer.start()
            val subscribe = subscribes.awaitRequest()
            consumer.stop()

            subscribe.complete()

            assertThat(subscribe.isClosed).isTrue()
        }

        @Test
        suspend fun `stopping a consumer while its subscribe is in flight`(): Unit = coroutineScope {

            val subscribes = HeldCreations.ofStreamConsumer()
            val consumer = orderedConsumer(subscribes, creationCloseWait = LONG_ENOUGH)
            consumer.start()
            val subscribe = subscribes.awaitRequest()

            val stopping = async { consumer.stop().also { subscribes.happened += STOPPED } }
            val readiness = consumer.readinessCheck.invoke(this)
            subscribe.complete()
            stopping.await()

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
            assertThat(subscribes.happened).containsExactly(CLOSED, STOPPED)
        }

        @Test
        suspend fun `completing a subscribe after the consumer closed on another topic's failure`(): Unit = coroutineScope {

            val subscribes = HeldCreations.ofStreamConsumer()
            val consumer = orderedConsumer(subscribes, creationCloseWait = LONG_ENOUGH, topics = setOf(topic, Topic.scalable(Name("payments"))))
            consumer.start()
            val failing = subscribes.awaitRequest(number = 1)
            val orphaned = subscribes.awaitRequest(number = 2)
            // Woken only once the consumer has closed every topic's stream, as closing fails the deliveries last.
            val receiving = async(start = CoroutineStart.UNDISPATCHED) { suspendCatchingFailures { consumer.receive() } }
            failing.complete()
            val closedWith = receiving.await()

            orphaned.complete()

            assertThat(orphaned.isClosed).isTrue()
            assertThat(closedWith).failedThrowing<PulsarClientUnsupported>()
        }
    }

    @Nested
    inner class SharedConsumer {

        @Test
        suspend fun `completing a subscribe after its consumer stopped`() {

            val subscribes = HeldCreations.ofQueueConsumer()
            val consumer = sharedConsumer(subscribes, creationCloseWait = NO_CLOSE_WAIT)
            consumer.start()
            val subscribe = subscribes.awaitRequest()
            consumer.stop()

            subscribe.complete()

            assertThat(subscribe.isClosed).isTrue()
        }

        @Test
        suspend fun `stopping a consumer while its subscribe is in flight`(): Unit = coroutineScope {

            val subscribes = HeldCreations.ofQueueConsumer()
            val consumer = sharedConsumer(subscribes, creationCloseWait = LONG_ENOUGH)
            consumer.start()
            val subscribe = subscribes.awaitRequest()

            val stopping = async { consumer.stop().also { subscribes.happened += STOPPED } }
            val readiness = consumer.readinessCheck.invoke(this)
            subscribe.complete()
            stopping.await()

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
            assertThat(subscribes.happened).containsExactly(CLOSED, STOPPED)
        }
    }

    @Nested
    inner class MessageProducer {

        @Test
        suspend fun `completing a creation after the producer stopped, its start cancelled while waiting for it`(): Unit = coroutineScope {

            val creations = HeldCreations.ofProducer()
            val producer = producer(creations, creationCloseWait = NO_CLOSE_WAIT)
            val starting = launch { producer.start() }
            val creation = creations.awaitRequest()
            starting.cancelAndJoin()
            producer.stop()

            creation.complete()

            assertThat(creation.isClosed).isTrue()
        }

        @Test
        suspend fun `starting a producer again after a start cancelled while it was being created`(): Unit = coroutineScope {

            val creations = HeldCreations.ofProducer()
            val producer = producer(creations)
            val starting = launch { producer.start() }
            val creation = creations.awaitRequest()
            starting.cancelAndJoin()
            creation.complete()

            producer.start()

            assertThat(creations.requestCount).isEqualTo(1)
        }

        @Test
        suspend fun `starting a producer again after a start cancelled while a creation outlived the close wait`(): Unit = coroutineScope {

            val time = TestTimeSource()
            val creations = HeldCreations.ofProducer()
            val producer = producer(creations, creationCloseWait = SHORT_CLOSE_WAIT, timeSource = time)
            val starting = launch { producer.start() }
            val outlived = creations.awaitRequest()
            starting.cancelAndJoin()
            time += SHORT_CLOSE_WAIT * 2

            val startingAgain = launch { producer.start() }
            val renewed = withTimeoutOrNull(LONG_ENOUGH) { creations.awaitRequest(number = 2) }
            outlived.complete()
            startingAgain.cancelAndJoin()

            assertThat(renewed).isNotNull()
            assertThat(outlived.isClosed).isTrue()
        }
    }

    private fun orderedConsumer(subscribes: HeldCreations<StreamConsumer<String>>, creationCloseWait: Duration, topics: Set<Topic> = setOf(topic)) = PulsarStreamMessageConsumer<String, String, String>(
        topics = topics,
        name = Name("orders-consumer"),
        subscriptionName = Name("orders"),
        options = PulsarStreamConsumerOptions(),
        creationCloseWait = creationCloseWait,
        newBuilder = { StreamConsumerBuilderSubscribingThrough(subscribes).consumerName("orders-consumer") },
        decode = { error("Nothing is received: the stand-in consumers hold no messages") },
        read = { _, decoded -> decoded },
    )

    private fun sharedConsumer(subscribes: HeldCreations<QueueConsumer<String>>, creationCloseWait: Duration) = PulsarSharedMessageConsumer<String, String, String>(
        topics = setOf(topic),
        name = Name("orders-consumer"),
        subscriptionName = Name("orders"),
        options = PulsarStreamConsumerOptions(),
        creationCloseWait = creationCloseWait,
        newBuilder = { standIn<QueueConsumerBuilder<String>>("a Queue consumer builder whose subscribe the test completes") { _, method -> if (method == "subscribeAsync") subscribes.request() else null } },
        decode = { error("Nothing is received: the stand-in consumers hold no messages") },
        read = { _, decoded -> decoded },
    )

    private fun producer(creations: HeldCreations<Producer<String>>, creationCloseWait: Duration = LONG_ENOUGH, timeSource: TimeSource = TimeSource.Monotonic) = PulsarMessageProducer(
        name = Name("orders-producer"),
        topic = topic,
        producerBuilder = standIn<ProducerBuilder<String>>("a producer builder whose creation the test completes") { builder, method ->
            when (method) {
                "producerName", "topic" -> builder
                "createAsync" -> creations.request()
                else -> null
            }
        },
        creationCloseWait = creationCloseWait,
        timeSource = timeSource,
    )

    /* Subscribes or creations that each complete when the test says, with a stand-in for what each makes, which records its close, in [happened] too. */
    private class HeldCreations<CREATED : Any>(private val createdType: Class<*>, private val asyncType: Class<*>) {

        private val held = MutableStateFlow<List<Held>>(emptyList())
        val happened: MutableList<String> = Collections.synchronizedList(mutableListOf())

        val requestCount: Int get() = held.value.size

        fun request(): CompletableFuture<CREATED> = Held().also { requested -> held.update { it + requested } }.creation

        // The [number]th request, counted from 1, once it's made.
        suspend fun awaitRequest(number: Int = 1): Held = held.first { it.size >= number }[number - 1]

        inner class Held {

            val creation = CompletableFuture<CREATED>()
            private val async: Any = standIn(asyncType, "what the test created, used asynchronously") { _, method -> if (method == "close") closed() else null }
            private val created: CREATED = standIn(createdType, "what the test created") { _, method -> async.takeIf { method == "async" } }
            @Volatile var isClosed = false
                private set

            fun complete() {
                creation.complete(created)
            }

            private fun closed(): CompletableFuture<Void> {

                isClosed = true
                happened += CLOSED
                return CompletableFuture.completedFuture(null)
            }
        }

        companion object {
            fun ofStreamConsumer() = HeldCreations<StreamConsumer<String>>(StreamConsumer::class.java, AsyncStreamConsumer::class.java)
            fun ofQueueConsumer() = HeldCreations<QueueConsumer<String>>(QueueConsumer::class.java, AsyncQueueConsumer::class.java)
            fun ofProducer() = HeldCreations<Producer<String>>(Producer::class.java, AsyncProducer::class.java)
        }
    }

    /*
     * The ordered consumer bounds its receive queue through the builder's own configuration field, which the internals read by name from the builder's own class, as v5's
     * builder declares it: so this stand-in declares that field itself, not in a base class, and keeps the consumer name set on it, as the adapter's factory sets one.
     */
    private class StreamConsumerBuilderSubscribingThrough(private val subscribes: HeldCreations<StreamConsumer<String>>) : StreamConsumerBuilder<String> by standIn("a Stream consumer builder whose subscribe the test completes", { _, _ -> null }) {

        private val conf = ConsumerConfigurationData<String>()

        override fun subscribeAsync() = subscribes.request()

        override fun consumerName(consumerName: String) = apply { conf.consumerName = consumerName }
    }

    private companion object {
        const val CLOSED = "closed what was created"
        const val STOPPED = "stop returned"
        // A close wait of zero: stop doesn't wait, so it returns before the test completes the creation.
        val NO_CLOSE_WAIT = Duration.ZERO
        // A close wait the test moves its clock past, so a creation still in flight outlives it.
        val SHORT_CLOSE_WAIT = 1.seconds
        // Long enough that stop waits until the test completes the creation.
        val LONG_ENOUGH = 30.seconds
    }
}

// Answers what [answer] answers for each method by name, besides what every object answers; anything else fails, naming the method.
@Suppress("UNCHECKED_CAST")
private fun <TYPE> standIn(type: Class<*>, description: String, answer: (proxy: Any, method: String) -> Any?): TYPE = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, arguments ->
    when (method.name) {
        "toString" -> description
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === arguments?.firstOrNull()
        else -> answer(proxy, method.name) ?: error("$description was asked for ${method.name}")
    }
} as TYPE

private inline fun <reified TYPE> standIn(description: String, noinline answer: (proxy: Any, method: String) -> Any?): TYPE = standIn(TYPE::class.java, description, answer)
