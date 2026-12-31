package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarSharedMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarStreamMessageConsumer
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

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

            val subscribe = HeldCreation.ofStreamConsumer()
            val consumer = orderedConsumer(subscribe, creationCloseWait = NO_WAIT)
            consumer.start()
            subscribe.awaitRequested()
            consumer.stop()

            subscribe.complete()

            assertThat(subscribe.isClosed).isTrue()
        }

        @Test
        suspend fun `stopping a consumer while its subscribe is in flight`(): Unit = coroutineScope {

            val subscribe = HeldCreation.ofStreamConsumer()
            val consumer = orderedConsumer(subscribe, creationCloseWait = LONG_ENOUGH)
            consumer.start()
            subscribe.awaitRequested()

            val stopping = async { consumer.stop().also { subscribe.happened += STOPPED } }
            val readiness = consumer.readinessCheck.invoke(this)
            subscribe.complete()
            stopping.await()

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
            assertThat(subscribe.happened).containsExactly(CLOSED, STOPPED)
        }
    }

    @Nested
    inner class SharedConsumer {

        @Test
        suspend fun `completing a subscribe after its consumer stopped`() {

            val subscribe = HeldCreation.ofQueueConsumer()
            val consumer = sharedConsumer(subscribe, creationCloseWait = NO_WAIT)
            consumer.start()
            subscribe.awaitRequested()
            consumer.stop()

            subscribe.complete()

            assertThat(subscribe.isClosed).isTrue()
        }

        @Test
        suspend fun `stopping a consumer while its subscribe is in flight`(): Unit = coroutineScope {

            val subscribe = HeldCreation.ofQueueConsumer()
            val consumer = sharedConsumer(subscribe, creationCloseWait = LONG_ENOUGH)
            consumer.start()
            subscribe.awaitRequested()

            val stopping = async { consumer.stop().also { subscribe.happened += STOPPED } }
            val readiness = consumer.readinessCheck.invoke(this)
            subscribe.complete()
            stopping.await()

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
            assertThat(subscribe.happened).containsExactly(CLOSED, STOPPED)
        }
    }

    @Nested
    inner class MessageProducer {

        @Test
        suspend fun `completing a creation after the producer stopped, its start cancelled while waiting for it`(): Unit = coroutineScope {

            val create = HeldCreation.ofProducer()
            val producer = producer(create, creationCloseWait = NO_WAIT)
            val starting = launch { producer.start() }
            create.awaitRequested()
            starting.cancelAndJoin()
            producer.stop()

            create.complete()

            assertThat(create.isClosed).isTrue()
        }

        @Test
        suspend fun `starting a producer again after a start cancelled while it was being created`(): Unit = coroutineScope {

            val create = HeldCreation.ofProducer()
            val producer = producer(create, creationCloseWait = LONG_ENOUGH)
            val starting = launch { producer.start() }
            create.awaitRequested()
            starting.cancelAndJoin()
            create.complete()

            producer.start()

            val requests = create.requests.get()
            assertThat(requests).isEqualTo(1)
        }
    }

    private fun orderedConsumer(subscribe: HeldCreation<StreamConsumer<String>>, creationCloseWait: Duration) = PulsarStreamMessageConsumer<String, String, String>(
        topics = setOf(topic),
        name = Name("orders-consumer"),
        subscriptionName = Name("orders"),
        options = PulsarStreamConsumerOptions(),
        creationCloseWait = creationCloseWait,
        newBuilder = { StreamConsumerBuilderSubscribingThrough(subscribe) },
        decode = { error("Nothing is received: the subscribe never hands a consumer over") },
        read = { _, decoded -> decoded },
    )

    private fun sharedConsumer(subscribe: HeldCreation<QueueConsumer<String>>, creationCloseWait: Duration) = PulsarSharedMessageConsumer<String, String, String>(
        topics = setOf(topic),
        name = Name("orders-consumer"),
        subscriptionName = Name("orders"),
        options = PulsarStreamConsumerOptions(),
        creationCloseWait = creationCloseWait,
        newBuilder = { standIn<QueueConsumerBuilder<String>>("a Queue consumer builder whose subscribe the test completes") { _, method -> if (method == "subscribeAsync") subscribe.request() else null } },
        decode = { error("Nothing is received: the subscribe never hands a consumer over") },
        read = { _, decoded -> decoded },
    )

    private fun producer(create: HeldCreation<Producer<String>>, creationCloseWait: Duration) = PulsarMessageProducer(
        name = Name("orders-producer"),
        topic = topic,
        producerBuilder = standIn<ProducerBuilder<String>>("a producer builder whose creation the test completes") { builder, method ->
            when (method) {
                "producerName", "topic" -> builder
                "createAsync" -> create.request()
                else -> null
            }
        },
        creationCloseWait = creationCloseWait,
    )

    /* A subscribe or a creation that completes when the test says, with a stand-in for what it makes, which records its close in [happened]. */
    private class HeldCreation<CREATED : Any>(createdType: Class<*>, asyncType: Class<*>) {

        private val requested = CompletableDeferred<Unit>()
        private val creation = CompletableFuture<CREATED>()
        val requests = AtomicInteger()
        val happened: MutableList<String> = Collections.synchronizedList(mutableListOf())
        private val async: Any = standIn(asyncType, "what the test created, used asynchronously") { _, method -> if (method == "close") closed() else null }
        private val created: CREATED = standIn(createdType, "what the test created") { _, method -> async.takeIf { method == "async" } }

        val isClosed: Boolean get() = CLOSED in happened

        fun request(): CompletableFuture<CREATED> {

            requests.incrementAndGet()
            requested.complete(Unit)
            return creation
        }

        suspend fun awaitRequested() = requested.await()

        fun complete() {
            creation.complete(created)
        }

        private fun closed(): CompletableFuture<Void> {

            happened += CLOSED
            return CompletableFuture.completedFuture(null)
        }

        companion object {
            fun ofStreamConsumer() = HeldCreation<StreamConsumer<String>>(StreamConsumer::class.java, AsyncStreamConsumer::class.java)
            fun ofQueueConsumer() = HeldCreation<QueueConsumer<String>>(QueueConsumer::class.java, AsyncQueueConsumer::class.java)
            fun ofProducer() = HeldCreation<Producer<String>>(Producer::class.java, AsyncProducer::class.java)
        }
    }

    /*
     * The ordered consumer bounds its receive queue through the builder's own configuration field, read by name from the builder's class as v5's builder declares it, so this
     * stand-in declares that field itself, and keeps the consumer name the adapter would set in it.
     */
    private class StreamConsumerBuilderSubscribingThrough(private val subscribe: HeldCreation<StreamConsumer<String>>) : StreamConsumerBuilder<String> by standIn("a Stream consumer builder whose subscribe the test completes", { _, _ -> null }) {

        private val conf = ConsumerConfigurationData<String>()

        override fun subscribeAsync() = subscribe.request()

        override fun consumerName(consumerName: String) = apply { conf.consumerName = consumerName }
    }

    private companion object {
        const val CLOSED = "closed what was created"
        const val STOPPED = "stop returned"
        // Short enough that stop returns before the test completes the creation.
        val NO_WAIT = 10.milliseconds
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
