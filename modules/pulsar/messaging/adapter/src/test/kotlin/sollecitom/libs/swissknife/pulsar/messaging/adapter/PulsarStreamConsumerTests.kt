package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isEmpty
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.avro.SchemaBuilder
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericDatumWriter
import org.apache.avro.io.EncoderFactory
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.messaging.domain.message.forkContext
import sollecitom.libs.swissknife.messaging.domain.topic.KeepsUnrecognisedTopicKinds
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.PulsarMessageId
import sollecitom.libs.swissknife.pulsar.messaging.internals.boundReceiveQueue
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.SegmentPositionCodec
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.createTenantAndNamespace
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.grantedPermits
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.pulsar.test.utils.segmentReceiveQueues
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/*
 * The ordered consumer against a broker with one entry bucket per segment: receive-order acknowledgement, skips that never acknowledge what the caller hasn't, lineage rows,
 * and readiness. JSON values make corrupt messages easy to write: any text that isn't JSON is one.
 */
@TestInstance(PER_CLASS)
class PulsarStreamConsumerTests : Generators by Generators.from() {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client()
    // Bounds how long a stop waits for a subscribe still in flight, so a test stopping one keeps within its own time limit.
    private val clientWithShortOperationTimeout = pulsar.client(settings = mapOf("pulsar.operation.timeout" to "5s"))
    private val admin = pulsar.admin()

    @Test
    suspend fun `a message arrives with the ID producing it returned, and its partition is its segment`() {

        val topic = newTopic()
        val produced = produce(topic, json(1))

        val received = consuming(topic) { it.receive() }

        assertThat(received.id).isEqualTo(produced)
        assertThat(received.id.partition).isEqualTo(Topic.Partition.of((produced as PulsarMessageId).segment))
    }

    @Test
    suspend fun `acknowledging the third of five, the fourth comes next after reopening`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        (1..5).forEach { produce(topic, json(it)) }
        val subscription = Name.random()

        consuming(topic, subscription) { consumer -> (1..3).map { consumer.receive() }.last().acknowledge() }
        val next = consuming(topic, subscription) { it.receive() }

        assertThat(next.value).isEqualTo(4)
    }

    @Test
    suspend fun `an undecodable message is skipped, and the next one is handed over`() {

        val topic = newTopic()
        produce(topic, "not json")
        produce(topic, json(2))

        val received = consuming(topic) { it.receive() }

        assertThat(received.value).isEqualTo(2)
    }

    @Test
    suspend fun `a message not acknowledged before a corrupt one is redelivered after a restart`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        produce(topic, json(1))
        produce(topic, "not json")
        produce(topic, json(3))
        val subscription = Name.random()

        consuming(topic, subscription) { consumer -> consumer.receive().also { consumer.receive() } }
        val redelivered = consuming(topic, subscription) { it.receive() }

        assertThat(redelivered.value).isEqualTo(1)
    }

    @Test
    suspend fun `two messages received without acknowledging, then a corrupt one, are both redelivered after a restart`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        produce(topic, json(1))
        produce(topic, json(2))
        produce(topic, "not json")
        produce(topic, json(4))
        val subscription = Name.random()

        consuming(topic, subscription) { consumer -> repeat(3) { consumer.receive() } }
        val redelivered = consuming(topic, subscription) { consumer -> listOf(consumer.receive().value, consumer.receive().value) }

        assertThat(redelivered).containsExactly(1, 2)
    }

    @Test
    suspend fun `lineage our producer writes reads back`() {

        val topic = newTopic()
        val parentId = produce(topic, json(1))
        val parent = consuming(topic) { it.receive() }
        val child = client.newMessageProducer(Name.random(), topic, Schema.string())
        child.produce(outboundMessage(key = "key", value = json(2), context = parent.forkContext()))
        child.stop()

        val received = consuming(topic) { consumer -> consumer.receive().let { consumer.receive() } }

        assertThat(received.context).isEqualTo(Message.Context(parentMessageId = parentId, originatingMessageId = parentId))
    }

    @Test
    suspend fun `a broken lineage envelope is skipped (row L1)`() {

        val topic = newTopic()
        produceRaw(topic, json(1), properties = mapOf(PARENT to "broken", ORIGINATING to "broken"))
        produce(topic, json(2))

        val received = consuming(topic) { it.receive() }

        assertThat(received.value).isEqualTo(2)
    }

    @Test
    suspend fun `a one-sided lineage is skipped (row L2)`() {

        val topic = newTopic()
        val parent = produce(topic, json(1))
        produceRaw(topic, json(2), properties = mapOf(PARENT to SegmentPositionCodec.write(parent)))
        produce(topic, json(3))

        val received = consuming(topic) { consumer -> consumer.receive().let { consumer.receive() } }

        assertThat(received.value).isEqualTo(3)
    }

    // Registering a schema again after a hard delete can reuse the deleted version, so the message must be the topic's last: it's neither handed over nor retried.
    @Test
    suspend fun `a message whose writer schema was deleted is skipped (row 1)`() {

        val topic = newTopic()
        val schema = SchemaBuilder.record("Paint").namespace("sollecitom.consumer.test").fields().requiredString("colour").endRecord()
        val raw = RawSchema(SchemaInfo.of(schema.fullName, SchemaType.AVRO, schema.toString().encodeToByteArray(), emptyMap()))
        val record = ByteArrayOutputStream().also { out -> EncoderFactory.get().binaryEncoder(out, null).also { GenericDatumWriter<Any>(schema).write(GenericData.Record(schema).apply { put("colour", "red") }, it); it.flush() } }.toByteArray()
        client.newProducer(raw).topic(topic.fullName.value).create().use { it.newMessage().value(record).send() }
        admin.schemas().deleteSchema(topic.fullName.value, true)
        val consumer = client.newAvroMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), read = { bytes, _ -> bytes.size })
        consumer.start()

        val received = withTimeoutOrNull(5.seconds) { consumer.receive() }
        val health = consumer.healthDetail
        consumer.stop()

        assertThat(received).isNull()
        assertThat(health).isEmpty()
    }

    @Test
    suspend fun `a consumer of a topic that doesn't exist fails its first readiness check after start, naming the topic`(): Unit = withTimeout(60.seconds) {

        val namespace = Topic.Namespace(Name.random(), Name.random())
        admin.createTenantAndNamespace(namespace.tenant.value, namespace.name.value, allowTopicCreation = false)
        val missing = Topic.scalable(Name.random(), namespace)
        val consumer = client.newJsonMessageConsumer(setOf(missing), consumerName = Name.random(), subscriptionName = Name.random(), read = { it.getInt("n") })
        consumer.start()

        // Checked once, at once: the check waits for the first subscribe attempt, as a service's start-up check relies on.
        val readiness = consumer.check()
        consumer.stop()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>().transform { it.reason }.contains(missing.fullName.value)
    }

    @OptIn(KeepsUnrecognisedTopicKinds::class)
    @Test
    fun `consuming from a topic of an unrecognised kind is refused by name`() {

        val unrecognised = Topic.parse("future://public/default/orders", unrecognisedKinds = Topic.UnrecognisedKinds.Keep)

        val attempt = catchingFailures { client.newJsonMessageConsumer(setOf(unrecognised), consumerName = Name.random(), subscriptionName = Name.random(), read = { it }) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>().transform { it.message }.isNotNull().contains("future://public/default/orders")
    }

    @Test
    suspend fun `on the shared consumer, messages a consumer leaves unacknowledged go to another`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        (1..3).forEach { produce(topic, json(it)) }
        val subscription = Name.random()
        val first = client.newSharedJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") })
        first.start()
        repeat(3) { withTimeout(30.seconds) { first.receive() } }
        first.stop()

        val second = client.newSharedJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") })
        second.start()
        val redelivered = (1..3).map { withTimeout(30.seconds) { second.receive() }.also { message -> message.acknowledge() }.value }.sorted()
        second.stop()

        assertThat(redelivered).containsExactly(1, 2, 3)
    }

    @Test
    suspend fun `a message whose receive() timed out while its decode was retried is handed over next, before any later one`(): Unit = withTimeout(90.seconds) {

        val topic = newTopic()
        produce(topic, "1")
        produce(topic, "2")
        val stalling = AtomicBoolean(true)
        val consumer = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), schema = StallingSchema(stalled = "1", stalling), options = QUICK_RETRY)
        consumer.start()

        val timedOut = withTimeoutOrNull(3.seconds) { consumer.receive() }
        stalling.set(false)
        val next = withTimeout(30.seconds) { consumer.receive() }
        val after = withTimeout(30.seconds) { consumer.receive() }
        consumer.stop()

        assertThat(timedOut).isNull()
        assertThat(next.value).isEqualTo("1")
        assertThat(after.value).isEqualTo("2")
    }

    @Test
    suspend fun `a message whose receive() timed out while its decode was retried isn't acknowledged, and comes back after a restart`(): Unit = withTimeout(90.seconds) {

        val topic = newTopic()
        produce(topic, "1")
        produce(topic, "2")
        val subscription = Name.random()
        val stalling = AtomicBoolean(true)
        val stalled = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, schema = StallingSchema(stalled = "1", stalling), options = QUICK_RETRY)
        stalled.start()
        val first = withTimeoutOrNull(3.seconds) { stalled.receive() }
        val second = withTimeoutOrNull(3.seconds) { stalled.receive() }
        stalled.stop()

        val redelivered = consumingStrings(topic, subscription) { it.receive() }

        assertThat(first).isNull()
        assertThat(second).isNull()
        assertThat(redelivered.value).isEqualTo("1")
    }

    @Test
    suspend fun `stopping a consumer ends a receive() waiting to retry a decode`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        produce(topic, "1")
        val consumer = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), schema = StallingSchema(stalled = "1", AtomicBoolean(true)), options = PulsarStreamConsumerOptions(decodeRetry = DecodeRetry(initialDelay = 1.minutes, maximumDelay = 1.minutes)))
        consumer.start()
        val receiving = async { suspendCatchingFailures { consumer.receive() } }
        delay(3.seconds)

        consumer.stop()
        val outcome = withTimeout(10.seconds) { receiving.await() }

        assertThat(outcome.isFailure).isTrue()
    }

    @Test
    suspend fun `starting a started consumer changes nothing, as it subscribes once and receives`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        produce(topic, json(1))
        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), read = { it.getInt("n") })

        consumer.start()
        consumer.start()
        val received = withTimeout(30.seconds) { consumer.receive() }
        val detail = consumer.healthDetail
        consumer.stop()

        assertThat(received.value).isEqualTo(1)
        assertThat(detail).isEmpty()
    }

    @Test
    suspend fun `a split mid-stream drains the parent before its children, and each child comes in full order`(): Unit = withTimeout(180.seconds) {

        val topic = newTopic()
        val producer = client.newMessageProducer(Name.random(), topic, Schema.string())
        (1..20).forEach { n -> producer.produce(outboundMessage(key = "key-$n", value = json(n))) }
        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), read = { it.getInt("n") })
        consumer.start()
        val beforeSplit = (1..10).map { withTimeout(30.seconds) { consumer.receive() }.also { it.acknowledge() } }

        admin.scalableTopics().splitSegment(topic.fullName.value, 0)
        (21..60).forEach { n -> producer.produce(outboundMessage(key = "key-$n", value = json(n))) }
        val afterSplit = (11..60).map { withTimeout(60.seconds) { consumer.receive() }.also { it.acknowledge() } }
        producer.stop()
        consumer.stop()

        val received = beforeSplit + afterSplit
        val parent = received.takeWhile { it.id.partition == Topic.Partition.of(0) }
        assertThat(parent.map { it.value }).isEqualTo((1..20).toList())
        received.drop(parent.size).groupBy { it.id.partition }.forEach { (partition, messages) ->
            assertThat(partition).isNotEqualTo(Topic.Partition.of(0))
            assertThat(messages.map { it.value }).isEqualTo(messages.map { it.value }.sorted())
        }
        assertThat(received.map { it.value }.sorted()).isEqualTo((1..60).toList())
    }

    @Test
    suspend fun `after a skip as a segment's last message and a split, the children start only once the skip is acknowledged`(): Unit = withTimeout(180.seconds) {

        val topic = newTopic()
        produce(topic, json(1))
        produce(topic, "not json")
        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), read = { it.getInt("n") })
        consumer.start()
        val first = withTimeout(30.seconds) { consumer.receive() }

        admin.scalableTopics().splitSegment(topic.fullName.value, 0)
        produce(topic, json(3))
        val whileSkipHeld = withTimeoutOrNull(10.seconds) { consumer.receive() }
        first.acknowledge()
        val afterSkipAcknowledged = withTimeout(60.seconds) { consumer.receive() }
        consumer.stop()

        assertThat(whileSkipHeld).isNull()
        assertThat(afterSkipAcknowledged.value).isEqualTo(3)
        assertThat(afterSkipAcknowledged.id.partition).isNotEqualTo(Topic.Partition.of(0))
    }

    // Dedup keeps the IDs of the 64 segments that delivered most recently, so a consumer holding 65 loses dedup for one, never a message.
    @Test
    suspend fun `a consumer holding more segments than dedup tracks receives every message`(): Unit = withTimeout(240.seconds) {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, segmentsCount = 65, isAllowAutoUpdateSchema = true) }
        val producer = client.newMessageProducer(Name.random(), topic, Schema.string())
        val values = (1..1_300).toList()
        values.forEach { n -> producer.produce(outboundMessage(key = "key-$n", value = json(n))) }
        producer.stop()
        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = Name.random(), read = { it.getInt("n") })
        consumer.start()

        val received = values.map { withTimeout(60.seconds) { consumer.receive() }.also { it.acknowledge() } }
        consumer.stop()

        assertThat(received.map { it.value }.sorted()).isEqualTo(values)
        assertThat(received.map { it.id.partition }.toSet().size).isEqualTo(65)
    }

    @Test
    suspend fun `the receive queue set on a Stream consumer builder reaches every segment consumer`(): Unit = withTimeout(60.seconds) {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, segmentsCount = 3, isAllowAutoUpdateSchema = true) }
        val builder = client.newStreamConsumer(Schema.string()).topic(topic.fullName.value).subscriptionName(Name.random().value)
        builder.boundReceiveQueue(NON_DEFAULT_RECEIVE_QUEUE)

        val consumer = builder.subscribe()
        val queues = consumer.segmentReceiveQueues()
        consumer.close()

        assertThat(queues).all {
            transform { it.keys }.isEqualTo(setOf(0L, 1L, 2L))
            transform { it.values.toSet() }.isEqualTo(setOf(NON_DEFAULT_RECEIVE_QUEUE))
        }
    }

    // Pulsar's own default is the adapter's, so only a value of its own proves the option is applied; on a one-segment topic with nothing to deliver, the broker's permits are the queue.
    @Test
    suspend fun `the ordered consumer's receive queue is the one its options set`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        val subscription = Name.random()
        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") }, options = PulsarStreamConsumerOptions(receiveQueueSize = NON_DEFAULT_RECEIVE_QUEUE))
        consumer.start()

        val permits = admin.grantedPermits(topic, subscription, timeout = 30.seconds)
        consumer.stop()

        assertThat(permits).isEqualTo(NON_DEFAULT_RECEIVE_QUEUE)
    }

    @Test
    suspend fun `the shared consumer's receive queue is the one its options set`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        val subscription = Name.random()
        val consumer = client.newSharedJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") }, options = PulsarStreamConsumerOptions(receiveQueueSize = NON_DEFAULT_RECEIVE_QUEUE))
        consumer.start()

        val permits = admin.grantedPermits(topic, subscription, timeout = 30.seconds)
        consumer.stop()

        assertThat(permits).isEqualTo(NON_DEFAULT_RECEIVE_QUEUE)
    }

    @Test
    suspend fun `with more consumers than segments, one consumer receives the segment in full order and the others stay idle, until it stops and another continues in order`(): Unit = withTimeout(180.seconds) {

        val topic = newTopic()
        val subscription = Name.random()
        val consumers = List(3) { client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") }) }
        val received = consumers.map { Collections.synchronizedList(mutableListOf<Int>()) }
        consumers.forEach { it.start() }
        val collecting = consumers.mapIndexed { index, consumer -> launch { collectAcknowledging(consumer, received[index]) } }

        produceKeyedAndKeyless(topic, 1..30)
        eventually { received.sumOf { it.size } == 30 }
        eventually { backlog(topic, subscription) == 0L }
        val active = received.indexOfFirst { it.isNotEmpty() }
        val firstRound = received.map { it.toList() }
        consumers[active].stop()
        produceKeyedAndKeyless(topic, 31..60)
        eventually { received.sumOf { it.size } == 60 }
        eventually { backlog(topic, subscription) == 0L }
        val secondRound = received.mapIndexed { index, values -> values.drop(firstRound[index].size) }
        collecting.forEach { it.cancel() }
        consumers.forEach { it.stop() }

        assertThat(firstRound.filter { it.isNotEmpty() }).containsExactly((1..30).toList())
        assertThat(secondRound.filter { it.isNotEmpty() }).containsExactly((31..60).toList())
        assertThat(secondRound[active]).isEmpty()
    }

    @Test
    suspend fun `with more consumers than segments, one stopping with messages unacknowledged hands the segment over, and the next owner resumes at the first of them in order`(): Unit = withTimeout(180.seconds) {

        val topic = newTopic()
        val subscription = Name.random()
        val consumers = List(3) { client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") }) }
        val received = consumers.map { Collections.synchronizedList(mutableListOf<Int>()) }
        val acknowledgingUpTo = AtomicInteger(20)
        consumers.forEach { it.start() }
        val collecting = consumers.mapIndexed { index, consumer -> launch { collectAcknowledging(consumer, received[index], upTo = acknowledgingUpTo::get) } }

        produceKeyedAndKeyless(topic, 1..30)
        eventually { received.sumOf { it.size } == 30 }
        eventually { backlog(topic, subscription) == 10L }
        val active = received.indexOfFirst { it.isNotEmpty() }
        val firstRound = received.map { it.toList() }
        acknowledgingUpTo.set(Int.MAX_VALUE)
        consumers[active].stop()
        produceKeyedAndKeyless(topic, 31..60)
        eventually { received.filterIndexed { index, _ -> index != active }.sumOf { it.size } == 40 }
        eventually { backlog(topic, subscription) == 0L }
        val secondRound = received.mapIndexed { index, values -> values.drop(firstRound[index].size) }
        collecting.forEach { it.cancel() }
        consumers.forEach { it.stop() }

        assertThat(firstRound[active]).isEqualTo((1..30).toList())
        assertThat(secondRound.filter { it.isNotEmpty() }).containsExactly((21..60).toList())
        assertThat(secondRound[active]).isEmpty()
    }

    @Test
    suspend fun `interleaved topics, closed and reopened, skip nothing`(): Unit = withTimeout(120.seconds) {

        val first = newTopic()
        val second = newTopic()
        (1..20).forEach { n -> produce(if (n % 2 == 0) second else first, json(n)) }
        val subscription = Name.random()

        val beforeClose = consumingTopics(setOf(first, second), subscription) { consumer -> List(10) { consumer.receive().also { it.acknowledge() } } }
        val seen = beforeClose.map { it.value }.toMutableSet()
        val afterReopen = consumingTopics(setOf(first, second), subscription) { consumer ->
            buildList { while (!seen.containsAll((1..20).toList())) add(consumer.receive().also { it.acknowledge(); seen += it.value }) }
        }

        assertThat(seen).isEqualTo((1..20).toSet())
        listOf(beforeClose, afterReopen).forEach { session ->
            listOf(first, second).forEach { topic -> session.filter { it.id.topic == topic }.map { it.value }.let { values -> assertThat(values).isEqualTo(values.sorted()) } }
        }
    }

    // A consumer stopped while it's still subscribing leaves nothing holding the segment, so the next one on its subscription receives.
    @Test
    suspend fun `starting a consumer on the subscription of one stopped as soon as it started`(): Unit = withTimeout(60.seconds) {

        val topic = newTopic()
        produce(topic, json(1))
        val subscription = Name.random()
        val stopped = clientWithShortOperationTimeout.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") })
        stopped.start()
        stopped.stop()

        val received = consuming(topic, subscription) { it.receive() }

        assertThat(received.value).isEqualTo(1)
    }

    @Test
    suspend fun `a skip as the last message of a segment that moves lets the release complete, and the new owner continues with nothing redelivered but the skip`(): Unit = withTimeout(180.seconds) {

        val topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, segmentsCount = 2, isAllowAutoUpdateSchema = true) }
        val keys = (1..20).map { "key-$it" }
        val producer = client.newMessageProducer(Name.random(), topic, Schema.string())
        keys.forEachIndexed { index, key -> producer.produce(outboundMessage(key = key, value = json(index + 1))) }
        keys.forEach { key -> producer.produce(outboundMessage(key = key, value = "not json")) }
        val subscription = Name.random()
        val first = client.newJsonMessageConsumer(setOf(topic), consumerName = Name("b-${Name.random().value}"), subscriptionName = subscription, read = { it.getInt("n") })
        first.start()
        val handedOver = List(20) { withTimeout(30.seconds) { first.receive() } }
        val afterTheSkips = withTimeoutOrNull(5.seconds) { first.receive() }

        val second = client.newJsonMessageConsumer(setOf(topic), consumerName = Name("a-${Name.random().value}"), subscriptionName = subscription, read = { it.getInt("n") })
        val secondAfter = Collections.synchronizedList(mutableListOf<Int>())
        second.start()
        val collectingSecond = launch { collectAcknowledging(second, secondAfter) }
        eventually { segmentsAssigned(topic, subscription, consumerName = second.name).isNotEmpty() }
        val secondWhileHeld = secondAfter.toList()
        handedOver.last().acknowledge()
        keys.forEachIndexed { index, key -> producer.produce(outboundMessage(key = key, value = json(100 + index + 1))) }
        producer.stop()
        val firstAfter = Collections.synchronizedList(mutableListOf<Int>())
        val collecting = listOf(launch { collectAcknowledging(first, firstAfter) }, collectingSecond)
        eventually(within = 90.seconds) { firstAfter.size + secondAfter.size >= 20 }
        eventually { backlog(topic, subscription) == 0L }
        collecting.forEach { it.cancel() }
        first.stop()
        second.stop()

        assertThat(afterTheSkips).isNull()
        assertThat(secondWhileHeld).isEmpty()
        assertThat(secondAfter).isNotEmpty()
        assertThat((firstAfter + secondAfter).sorted()).isEqualTo((101..120).toList())
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        clientWithShortOperationTimeout.close()
        admin.close()
        pulsar.stop()
    }

    private fun newTopic(): Topic = Topic.scalable(Name.random(), Topic.Namespace(Name.random(), Name.random())).also { admin.ensureTopicExists(it, isAllowAutoUpdateSchema = true) }

    private suspend fun produce(topic: Topic, value: String): Message.Id {

        val producer = client.newMessageProducer(Name.random(), topic, Schema.string())
        return producer.produce(outboundMessage(key = "key", value = value)).also { producer.stop() }
    }

    private fun produceRaw(topic: Topic, value: String, properties: Map<String, String>) {
        client.newProducer(Schema.string()).topic(topic.fullName.value).create().use { it.newMessage().value(value).properties(properties).send() }
    }

    private suspend fun <RESULT> consuming(topic: Topic, subscription: Name = Name.random(), action: suspend (MessageConsumer<Int>) -> RESULT): RESULT {

        val consumer = client.newJsonMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") })
        consumer.start()
        return try {
            withTimeout(30.seconds) { action(consumer) }
        } finally {
            consumer.stop()
        }
    }

    private suspend fun <RESULT> consumingStrings(topic: Topic, subscription: Name, action: suspend (MessageConsumer<String>) -> RESULT): RESULT {

        val consumer = client.newMessageConsumer(setOf(topic), consumerName = Name.random(), subscriptionName = subscription, schema = Schema.string())
        consumer.start()
        return try {
            withTimeout(30.seconds) { action(consumer) }
        } finally {
            consumer.stop()
        }
    }

    // Acknowledges each message whose value is at most what [upTo] says when it arrives; one above it is kept unacknowledged.
    private suspend fun collectAcknowledging(consumer: MessageConsumer<Int>, into: MutableList<Int>, upTo: () -> Int = { Int.MAX_VALUE }) {
        // receive() fails once the consumer is stopped, which ends the collection.
        val _ = suspendCatchingFailures {
            while (true) consumer.receive().also { into += it.value }.let { message -> if (message.value <= upTo()) message.acknowledge() }
        }
    }

    // The messages of [subscription] the broker holds unacknowledged, so a test can wait until acknowledgements have gone out.
    private fun backlog(topic: Topic, subscription: Name): Long? = admin.scalableTopics().getStats(topic.fullName.value).subscriptions[subscription.value]?.msgBacklog

    // The segments the broker has assigned to [consumerName] on [subscription].
    private fun segmentsAssigned(topic: Topic, subscription: Name, consumerName: Name): List<Long> = admin.scalableTopics().getStats(topic.fullName.value).subscriptions[subscription.value]?.consumers?.filter { it.consumerName == consumerName.value }?.flatMap { it.segmentIds } ?: emptyList()

    private fun produceKeyedAndKeyless(topic: Topic, values: IntRange) {
        client.newProducer(Schema.string()).topic(topic.fullName.value).create().use { producer ->
            values.forEach { n -> producer.newMessage().value(json(n)).let { message -> if (n % 2 == 0) message.key("key-$n") else message }.send() }
        }
    }

    private suspend fun <RESULT> consumingTopics(topics: Set<Topic>, subscription: Name, action: suspend (MessageConsumer<Int>) -> RESULT): RESULT {

        val consumer = client.newJsonMessageConsumer(topics, consumerName = Name.random(), subscriptionName = subscription, read = { it.getInt("n") })
        consumer.start()
        return try {
            withTimeout(60.seconds) { action(consumer) }
        } finally {
            consumer.stop()
        }
    }

    private suspend fun eventually(within: kotlin.time.Duration = 60.seconds, condition: () -> Boolean) = withTimeout(within) { while (!condition()) delay(200) }

    private suspend fun ReadinessAwareMessageConsumer<*>.check(): ReadinessCheckResult = kotlinx.coroutines.coroutineScope { readinessCheck() }

    private fun json(n: Int) = """{"n":$n}"""

    /* Strings, whose decode of [stalled] fails while [stalling] is set: a decode the consumer retries in place. */
    private class StallingSchema(private val stalled: String, private val stalling: AtomicBoolean) : Schema<String> {
        override fun encode(message: String) = message.encodeToByteArray()
        override fun decode(bytes: ByteArray) = bytes.decodeToString().also { check(it != stalled || !stalling.get()) { "Decoding $it stalls" } }
        override fun schemaInfo(): SchemaInfo = Schema.string().schemaInfo()
    }

    /* Writes its bytes as they are, under whatever schema it declares. */
    private class RawSchema(private val info: SchemaInfo) : Schema<ByteArray> {
        override fun encode(message: ByteArray) = message
        override fun decode(bytes: ByteArray) = bytes
        override fun schemaInfo() = info
    }

    private companion object {
        val QUICK_RETRY = PulsarStreamConsumerOptions(decodeRetry = DecodeRetry(initialDelay = 100.milliseconds, maximumDelay = 100.milliseconds))
        const val PARENT = "swissknife-protocol-MESSAGE-CONTEXT-PARENT-MESSAGE-ID"
        const val ORIGINATING = "swissknife-protocol-MESSAGE-CONTEXT-ORIGINATING-MESSAGE-ID"
        // A queue other than Pulsar's own default and the adapter's, 1,000, so a test of it fails if the setting isn't applied.
        const val NON_DEFAULT_RECEIVE_QUEUE = 25
    }
}
