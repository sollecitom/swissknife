package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isSuccess
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.config.CompressionPolicy
import org.apache.pulsar.client.api.v5.config.CompressionType
import org.apache.pulsar.client.api.v5.config.MemorySize
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.createTenantAndNamespace
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.pulsar.test.utils.withBrokerEnv
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed
import sollecitom.libs.swissknife.pulsar.utils.newClient
import java.util.UUID
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/* The v5 producer against a broker whose limit is 17 MiB, with clients whose message size limit L comes from the environment, as a service's does. */
@TestInstance(PER_CLASS)
class PulsarProducerTests {

    private val pulsar = newPulsarContainer().withBrokerEnv(mapOf("maxMessageSize" to "17825792", "nettyMaxFrameSizeBytes" to "17836032")).apply { start() }
    private val admin = pulsar.admin()
    private val configuration = PulsarClientConfiguration(root = "pulsar")
    private val client = clientWithLimit("16MiB")

    @Test
    suspend fun `a produced message's ID names where it was written`() {

        val topic = newTopic()
        val producer = client.newMessageProducer(newName(), topic, Schema.string())

        val id = producer.produce(outboundMessage(key = "key", value = "value"))
        producer.stop()

        assertThat(id).isInstanceOf<PulsarMessageId>().all {
            transform { it.topic }.isEqualTo(topic)
            transform { it.batchIndex }.isEqualTo(PulsarMessageId.NOT_BATCHED)
        }
    }

    @Test
    suspend fun `a value of exactly the message size limit is published`(): Unit = withTimeout(60.seconds) {

        val producer = client.newMessageProducer(newName(), newTopic(), Schema.bytes())

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = Random.nextBytes(SIXTEEN_MIB))) }
        producer.stop()

        assertThat(result).isSuccess()
    }

    @Test
    suspend fun `a value one byte over the message size limit is refused as too large, not published`(): Unit = withTimeout(60.seconds) {

        val producer = client.newMessageProducer(newName(), newTopic(), Schema.bytes())

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = Random.nextBytes(SIXTEEN_MIB + 1))) }
        producer.stop()

        assertThat(result).isRefusedAs(Problem.Refused.TooLarge)
    }

    // A client whose limit is above the broker's lets the value through its own check, and Pulsar refuses it against the broker's limit.
    @Test
    suspend fun `a value under the client's limit but over the broker's is refused as too large, not published`(): Unit = withTimeout(60.seconds) {

        clientWithLimit("32MiB").use { generous ->
            val producer = generous.newMessageProducer(newName(), newTopic(), Schema.bytes())

            val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = Random.nextBytes(EIGHTEEN_MIB))) }
            producer.stop()

            assertThat(result).isRefusedAs(Problem.Refused.TooLarge)
        }
    }

    @Test
    suspend fun `the limit applies before compression`(): Unit = withTimeout(60.seconds) {

        clientWithLimit("1MiB").use { small ->
            val producer = small.newMessageProducer(newName(), newTopic(), Schema.bytes()) { compressionPolicy(CompressionPolicy.of(CompressionType.ZLIB)) }

            val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = ByteArray(1024 * 1024 + 1))) }
            producer.stop()

            assertThat(result).isRefusedAs(Problem.Refused.TooLarge)
        }
    }

    @Test
    suspend fun `a value the schema can't encode is refused as not encodable, as v5 passes the schema's failure on`() {

        val producer = client.newMessageProducer(newName(), newTopic(), RefusingSchema)

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }
        producer.stop()

        assertThat(result).isRefusedAs(Problem.Refused.NotEncodable)
    }

    // Pulsar admits a send while the client's memory in use is within the limit, so one send in flight fills a small limit, and the next fails at once.
    @Test
    suspend fun `a full memory limit fails the send at once rather than blocking it`(): Unit = withTimeout(30.seconds) {

        val limited = configuration.newClient(Environment.from(configuration.brokerUrl.name to pulsar.pulsarBrokerUrl)) { memoryLimit(MemorySize.ofBytes(1024)) }
        limited.use {
            val producer = it.newMessageProducer(newName(), newTopic(), Schema.bytes())
            producer.start()
            val inFlight = async(start = CoroutineStart.UNDISPATCHED) { producer.produce(outboundMessage(key = "key", value = Random.nextBytes(4 * 1024 * 1024))) }

            val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = Random.nextBytes(1024))) }
            inFlight.await()
            producer.stop()

            assertThat(result).isFailure().isInstanceOf<MessagePublishingFailed>().all {
                transform { failure -> failure.problem }.isEqualTo(Problem.Unavailable.MemoryLimitFull)
                transform { failure -> failure.effect }.isEqualTo(Effect.NotPublished)
            }
        }
    }

    @Test
    suspend fun `producing after the producer stopped is refused as a closed producer, not published`() {

        val producer = client.newMessageProducer(newName(), newTopic(), Schema.string())
        producer.produce(outboundMessage(key = "key", value = "first"))
        producer.stop()

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "second")) }

        assertThat(result).isRefusedAs(Problem.Refused.ProducerClosed)
    }

    @Test
    suspend fun `producing to a topic that doesn't exist is refused as a missing topic, not published`() {

        val namespace = Topic.Namespace(tenant = newName(), name = newName())
        admin.createTenantAndNamespace(namespace.tenant.value, namespace.name.value, allowTopicCreation = false)
        val producer = client.newMessageProducer(newName(), Topic.scalable(newName(), namespace), Schema.string())

        val result = suspendCatchingFailures { producer.produce(outboundMessage(key = "key", value = "value")) }
        producer.stop()

        assertThat(result).isRefusedAs(Problem.Refused.MissingTopic)
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun newName() = Name(UUID.randomUUID().toString())

    private fun clientWithLimit(limit: String): PulsarClient = configuration.newClient(Environment.from(configuration.brokerUrl.name to pulsar.pulsarBrokerUrl, configuration.messageSizeLimit.name to limit))

    private fun newTopic(): Topic = Topic.scalable(Name(UUID.randomUUID().toString())).also { admin.scalableTopics().createScalableTopic(it.fullName.value, 1) }

    private fun assertk.Assert<Result<Message.Id>>.isRefusedAs(reason: Problem.Refused) = isFailure().isInstanceOf<MessagePublishingFailed>().all {
        transform { it.problem }.isEqualTo(reason)
        transform { it.effect }.isEqualTo(Effect.NotPublished)
    }

    /* A schema that can't encode anything, as ours throw: ValueEncodingFailed. */
    private object RefusingSchema : Schema<String> {
        override fun encode(message: String): ByteArray = throw ValueEncodingFailed(IllegalArgumentException("not encodable"))
        override fun decode(bytes: ByteArray) = bytes.decodeToString()
        override fun schemaInfo(): SchemaInfo = Schema.string().schemaInfo()
    }

    private companion object {
        const val SIXTEEN_MIB = 16 * 1024 * 1024
        const val EIGHTEEN_MIB = 18 * 1024 * 1024
    }
}
