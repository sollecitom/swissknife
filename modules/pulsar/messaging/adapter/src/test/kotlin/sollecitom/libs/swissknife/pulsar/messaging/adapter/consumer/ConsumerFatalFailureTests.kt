package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import kotlinx.coroutines.coroutineScope
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.domain.text.OutsideText
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarStreamConsumerOptions
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds

/*
 * A fatal failure in a consumer's own coroutine reaches its caller: the consumer closes with it, so receive() throws it for the caller's failure policy to halt on, and readiness
 * fails. The shared consumer's pump subscribes through a builder alone, so a stand-in builder can fail it without a broker; the ordered consumer closes through the same path.
 */
@TestInstance(PER_CLASS)
class ConsumerFatalFailureTests {

    private val topic = Topic.scalable(Name("orders"))

    @Test
    suspend fun `a fatal failure while subscribing closes the consumer with it, so receive() throws it and readiness fails with its message escaped`(): Unit = coroutineScope {

        val fatal = LinkageError(FATAL_MESSAGE)
        val consumer = PulsarSharedMessageConsumer<String, String, String>(
            topics = setOf(topic),
            name = Name("orders-consumer"),
            subscriptionName = Name("orders"),
            options = PulsarStreamConsumerOptions(),
            creationCloseWait = 1.seconds,
            newBuilder = { subscribingFailsWith(fatal) },
            decode = { error("The pump fails before anything is received") },
            read = { _, decoded -> decoded },
        )

        consumer.start()
        val receiving = assertFailure { consumer.receive() }
        val readiness = consumer.readinessCheck.invoke(this)
        consumer.stop()

        receiving.isInstanceOf<LinkageError>().hasMessage(FATAL_MESSAGE)
        assertThat(readiness).isEqualTo(ReadinessCheckResult.Failed(OutsideText.forLogs(FATAL_MESSAGE)))
    }

    // Only subscribing is reached: the pump fails before it has a consumer to receive from.
    @Suppress("UNCHECKED_CAST")
    private fun subscribingFailsWith(failure: Throwable): QueueConsumerBuilder<String> = Proxy.newProxyInstance(QueueConsumerBuilder::class.java.classLoader, arrayOf(QueueConsumerBuilder::class.java)) { proxy, method, arguments ->
        when (method.name) {
            "subscribeAsync" -> CompletableFuture.failedFuture<Any>(failure)
            "toString" -> "a Queue consumer builder whose subscribe fails"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === arguments?.firstOrNull()
            else -> error("A Queue consumer builder whose subscribe fails was asked for ${method.name}")
        }
    } as QueueConsumerBuilder<String>

    private companion object {
        // A line break, as outside text could carry to forge a log line.
        const val FATAL_MESSAGE = "a class that can't link\nforged line"
    }
}
