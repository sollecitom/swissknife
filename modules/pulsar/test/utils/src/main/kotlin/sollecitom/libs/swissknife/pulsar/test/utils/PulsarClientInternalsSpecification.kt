package sollecitom.libs.swissknife.pulsar.test.utils

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.prop
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.api.v5.config.MemorySize
import org.apache.pulsar.client.api.v5.config.SubscriptionInitialPosition
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.impl.BatchMessageIdImpl
import org.apache.pulsar.client.impl.v5.MessageIdV5
import org.junit.jupiter.api.Test
import sollecitom.libs.swissknife.pulsar.messaging.internals.AssignmentWatching
import sollecitom.libs.swissknife.pulsar.messaging.internals.BUILT_AGAINST_PULSAR_VERSION
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.SegmentPosition
import sollecitom.libs.swissknife.pulsar.messaging.internals.VectorAcknowledgement
import sollecitom.libs.swissknife.pulsar.messaging.internals.boundReceiveQueue
import sollecitom.libs.swissknife.pulsar.messaging.internals.messageSizeLimit
import sollecitom.libs.swissknife.pulsar.messaging.internals.operationTimeout
import sollecitom.libs.swissknife.pulsar.messaging.internals.runtimePulsarVersion
import sollecitom.libs.swissknife.pulsar.messaging.internals.segmentPosition
import java.time.Duration
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds

/**
 * The no-broker contract test of what the Pulsar adapter reaches inside Pulsar's client: run it, with a one-line runner, wherever the adapter runs (swissknife's adapter, pillar's
 * Pulsar modules, each service's starter), so a Pulsar version a build actually resolves that differs from swissknife's fails that build, not a consumer in production. It needs
 * no broker: the client points at an address nothing listens on, and connects only when used.
 */
interface PulsarClientInternalsSpecification {

    @Test
    fun `the Pulsar version on the runtime classpath is the one swissknife was built against`() {

        assertThat(runtimePulsarVersion()).isInstanceOf<Reached.Applied<String>>().prop(Reached.Applied<String>::value).isEqualTo(BUILT_AGAINST_PULSAR_VERSION)
    }

    @Test
    fun `a Stream consumer builder's receive queue is bounded, and reads back`() {

        withUnreachableClient { client ->
            val builder = client.newStreamConsumer(Schema.string()).topic("topic://public/default/contract").subscriptionName("contract")

            assertThat(builder.boundReceiveQueue(NON_DEFAULT_RECEIVE_QUEUE)).isInstanceOf<Reached.Applied<Unit>>()
        }
    }

    @Test
    fun `a builder of another class is refused, naming what's missing`() {

        assertThat(StandInBuilder.boundReceiveQueue(NON_DEFAULT_RECEIVE_QUEUE)).isInstanceOf<Reached.Refused>().prop(Reached.Refused::cause).transform { it.toString() }.contains("conf")
    }

    @Test
    fun `the acknowledgement vector's path resolves`() {

        assertThat(VectorAcknowledgement.resolve()).isInstanceOf<Reached.Applied<VectorAcknowledgement>>()
    }

    @Test
    fun `the assignment listener and the release check resolve`() {

        assertThat(AssignmentWatching.resolve()).isInstanceOf<Reached.Applied<AssignmentWatching>>()
    }

    @Test
    fun `a v5 message ID is framed and read`() {

        val id = MessageIdV5(BatchMessageIdImpl(3, 4, -1, 5), 2)

        assertThat(id.segmentPosition()).isInstanceOf<Reached.Applied<SegmentPosition>>().prop(Reached.Applied<SegmentPosition>::value).isEqualTo(SegmentPosition(segment = 2, ledger = 3, entry = 4, batchIndex = 5))
    }

    @Test
    fun `a client's message size limit reads back`() {

        withUnreachableClient(limit = 4096) { client ->

            assertThat(client.messageSizeLimit()).isInstanceOf<Reached.Applied<Long?>>().prop(Reached.Applied<Long?>::value).isNotNull().isEqualTo(4096L)
        }
    }

    @Test
    fun `a client's operation timeout reads back`() {

        withUnreachableClient(operationTimeout = Duration.ofSeconds(7)) { client ->

            assertThat(client.operationTimeout()).isInstanceOf<Reached.Applied<kotlin.time.Duration>>().prop(Reached.Applied<kotlin.time.Duration>::value).isEqualTo(7.seconds)
        }
    }

    private fun withUnreachableClient(limit: Long = 1024, operationTimeout: Duration = Duration.ofSeconds(30), test: (PulsarClient) -> Unit) = PulsarClient.builder().serviceUrl("pulsar://localhost:1").maxMessageUncompressedSize(MemorySize.ofBytes(limit)).operationTimeout(operationTimeout).build().use(test)

    /* A builder that isn't Pulsar's: what a Pulsar build that moved its configuration would look like to the adapter. */
    private object StandInBuilder : StreamConsumerBuilder<String> {
        override fun subscribe(): StreamConsumer<String> = throw UnsupportedOperationException()
        override fun subscribeAsync(): CompletableFuture<StreamConsumer<String>> = throw UnsupportedOperationException()
        override fun topic(topicName: String) = this
        override fun namespace(namespace: String) = this
        override fun namespace(namespace: String, propertyFilters: Map<String, String>) = this
        override fun subscriptionName(subscriptionName: String) = this
        override fun subscriptionProperties(properties: Map<String, String>) = this
        override fun subscriptionInitialPosition(position: SubscriptionInitialPosition) = this
        override fun consumerName(consumerName: String) = this
        override fun acknowledgmentGroupTime(delay: Duration) = this
        override fun readCompacted(readCompacted: Boolean) = this
        override fun encryptionPolicy(policy: org.apache.pulsar.client.api.v5.config.ConsumerEncryptionPolicy) = this
        override fun property(key: String, value: String) = this
        override fun properties(properties: Map<String, String>) = this
    }
}

// A queue other than Pulsar's own default, which the adapter's also is, so reading it back proves the setting was applied.
private const val NON_DEFAULT_RECEIVE_QUEUE = 25
