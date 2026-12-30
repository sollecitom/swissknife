package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.containsOnly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import assertk.assertions.isNotEmpty
import assertk.assertions.isTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionUnassigned
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.util.Collections
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/*
 * The partition-assignment-aware consumer against a broker with one entry bucket per segment and autoscaling off; splits and merges are made by admin call. Each consumer's
 * events and the messages it's handed are written to one log as they happen, "A<segment>", "U<segment>" and "M<segment>:<value>": the events by a collector that runs as each
 * event is emitted, so the log has emission order.
 */
@TestInstance(PER_CLASS)
class PulsarPartitionAssignmentAwareConsumerTests {

    private val pulsar = newPulsarContainer().apply { start() }
    private val client = pulsar.client()
    private val admin = pulsar.admin()
    private val collectors = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Test
    fun `one consumer on a two-segment topic is assigned both before any message, and every message's partition is one of them`() = test(timeout = 90.seconds) {

        val topic = newTopic(segments = 2)
        val produced = produceKeyed(topic, count = 20)
        val consumer = watchedConsumer(topic)

        repeat(produced.size) { withTimeout(30.seconds) { consumer.receiveAndAcknowledge() } }
        consumer.stop()

        val assigned = consumer.assigned()
        assertThat(assigned).isEqualTo(setOf(0L, 1L))
        assertThat(consumer.received().map { it.first }.toSet()).containsOnly(*assigned.toTypedArray())
        assigned.forEach { segment -> consumer.assertAssignedBeforeItsMessages(segment) }
    }

    @Test
    fun `a moved segment is unassigned only once its last message is acknowledged, and its new owner is assigned it before its messages`() = test(timeout = 180.seconds) {

        val topic = newTopic(segments = 2)
        val subscription = newName()
        produceKeyed(topic, count = 20)
        val first = watchedConsumer(topic, subscription, name = "b-${newName()}")
        val held = (1..20).map { withTimeout(30.seconds) { first.receive() } }

        val second = watchedConsumer(topic, subscription, name = "a-${newName()}")
        delay(5.seconds)
        val unassignedWhileHeld = first.unassigned()
        held.last().acknowledge()
        val moved = eventually { first.unassigned().singleOrNull() }
        produceKeyed(topic, count = 40)
        val secondReceived = drain(second, quietFor = 5.seconds)
        drain(first, quietFor = 5.seconds)
        first.stop()
        second.stop()

        assertThat(unassignedWhileHeld).isEmpty()
        assertThat(first.messagesAfter("U$moved").map { it.first }).doesNotContain(moved)
        assertThat(secondReceived.map { it.id.partition?.id }.toSet()).containsOnly(moved)
        second.assertAssignedBeforeItsMessages(moved)
    }

    @Test
    fun `a split unassigns the parent after its last message, and assigns each child, with a new id, before its first`() = test(timeout = 180.seconds) {

        val topic = newTopic(segments = 1)
        produceKeyed(topic, count = 10)
        val consumer = watchedConsumer(topic)
        repeat(10) { withTimeout(30.seconds) { consumer.receiveAndAcknowledge() } }

        admin.scalableTopics().splitSegment(topic.fullName.value, 0)
        produceKeyed(topic, count = 20)
        repeat(20) { withTimeout(60.seconds) { consumer.receiveAndAcknowledge() } }
        eventually { consumer.unassigned().takeIf { 0L in it } }
        consumer.stop()

        val children = consumer.assigned() - 0L
        assertThat(children).isNotEmpty()
        assertThat(consumer.indexOf("U0")).isGreaterThan(consumer.lastIndexOfMessage(0))
        children.forEach { child -> consumer.assertAssignedBeforeItsMessages(child) }
    }

    @Test
    fun `a merge unassigns both parents after their last messages, and assigns the child, with a new id, before its first`() = test(timeout = 180.seconds) {

        val topic = newTopic(segments = 2)
        produceKeyed(topic, count = 20)
        val consumer = watchedConsumer(topic)
        repeat(20) { withTimeout(30.seconds) { consumer.receiveAndAcknowledge() } }

        admin.scalableTopics().mergeSegments(topic.fullName.value, 0, 1)
        produceKeyed(topic, count = 20)
        repeat(20) { withTimeout(60.seconds) { consumer.receiveAndAcknowledge() } }
        eventually { consumer.unassigned().takeIf { it.containsAll(listOf(0L, 1L)) } }
        consumer.stop()

        val children = consumer.assigned() - setOf(0L, 1L)
        assertThat(children.size).isEqualTo(1)
        listOf(0L, 1L).forEach { parent -> assertThat(consumer.indexOf("U$parent")).isGreaterThan(consumer.lastIndexOfMessage(parent)) }
        consumer.assertAssignedBeforeItsMessages(children.single())
    }

    @Test
    fun `a consumer that stops unassigns what it held, and the one taking over is assigned it before its messages`() = test(timeout = 180.seconds) {

        val topic = newTopic(segments = 2)
        val subscription = newName()
        val first = watchedConsumer(topic, subscription, name = "b-${newName()}")
        val second = watchedConsumer(topic, subscription, name = "a-${newName()}")
        val secondHeld = eventually { second.assigned().singleOrNull() }

        second.stop()
        produceKeyed(topic, count = 40)
        drain(first, quietFor = 5.seconds)
        first.stop()

        assertThat(second.unassigned()).isEqualTo(listOf(secondHeld))
        assertThat(first.received().map { it.first }.toSet()).containsOnly(0L, 1L)
        first.assertAssignedBeforeItsMessages(secondHeld)
    }

    @AfterAll
    fun stopPulsar() {
        collectors.cancel()
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun newName() = UUID.randomUUID().toString()

    private fun newTopic(segments: Int): Topic = Topic.scalable(Name(newName()), Topic.Namespace(Name(newName()), Name(newName()))).also { admin.ensureTopicExists(it, segmentsCount = segments, isAllowAutoUpdateSchema = true) }

    private suspend fun produceKeyed(topic: Topic, count: Int): List<String> {

        val producer = client.newMessageProducer(Name(newName()), topic, Schema.string())
        val values = (1..count).map { "${newName()}-$it" }
        values.forEach { value -> producer.produce(outboundMessage(key = value, value = value)) }
        producer.stop()
        return values
    }

    private suspend fun watchedConsumer(topic: Topic, subscription: String = newName(), name: String = newName()): Watched {

        val consumer = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic), consumerName = Name(name), subscriptionName = Name(subscription), schema = Schema.string())
        val log = Collections.synchronizedList(mutableListOf<String>())
        collectors.launch(start = CoroutineStart.UNDISPATCHED) {
            consumer.partitionAssignmentChanges.collect { change ->
                log += when (change) {
                    is PartitionAssigned -> "A${change.topicPartition.partition.id}"
                    is PartitionUnassigned -> "U${change.topicPartition.partition.id}"
                }
            }
        }
        consumer.start()
        return Watched(consumer, log)
    }

    // Receives and acknowledges until nothing arrives for [quietFor].
    private suspend fun drain(consumer: Watched, quietFor: Duration): List<ReceivedMessage<String>> {

        val received = mutableListOf<ReceivedMessage<String>>()
        while (true) received += withTimeoutOrNull(quietFor) { consumer.receiveAndAcknowledge() } ?: break
        return received
    }

    private suspend fun <VALUE : Any> eventually(within: Duration = 30.seconds, probe: () -> VALUE?): VALUE = withTimeout(within) {
        var value = probe()
        while (value == null) {
            delay(200)
            value = probe()
        }
        value
    }

    private class Watched(private val consumer: ReadinessAwarePartitionAssignmentAwareMessageConsumer<String>, private val log: MutableList<String>) {

        suspend fun receive(): ReceivedMessage<String> = consumer.receive().also { log += "M${it.id.partition?.id}:${it.value}" }

        suspend fun receiveAndAcknowledge(): ReceivedMessage<String> = receive().also { it.acknowledge() }

        suspend fun stop() = consumer.stop()

        fun snapshot(): List<String> = synchronized(log) { log.toList() }

        fun assigned(): Set<Long> = snapshot().filter { it.startsWith("A") }.map { it.drop(1).toLong() }.toSet()

        fun unassigned(): List<Long> = snapshot().filter { it.startsWith("U") }.map { it.drop(1).toLong() }

        fun received(): List<Pair<Long, String>> = snapshot().filter { it.startsWith("M") }.map { entry -> entry.drop(1).substringBefore(":").toLong() to entry.substringAfter(":") }

        fun indexOf(entry: String): Int = snapshot().indexOf(entry)

        fun lastIndexOfMessage(segment: Long): Int = snapshot().indexOfLast { it.startsWith("M$segment:") }

        fun messagesAfter(entry: String): List<Pair<Long, String>> = snapshot().let { all -> all.drop(all.indexOf(entry) + 1) }.filter { it.startsWith("M") }.map { it.drop(1).substringBefore(":").toLong() to it.substringAfter(":") }

        // Each run of a partition's messages follows an assignment of it, with no unassignment in between.
        fun assertAssignedBeforeItsMessages(segment: Long) {

            var held = false
            snapshot().forEach { entry ->
                when {
                    entry == "A$segment" -> held = true
                    entry == "U$segment" -> held = false
                    entry.startsWith("M$segment:") -> assertThat(held, "partition $segment assigned when its message $entry was handed over").isTrue()
                }
            }
            assertThat(snapshot().indexOf("A$segment")).isLessThan(snapshot().indexOfFirst { it.startsWith("M$segment:") }.takeIf { it >= 0 } ?: Int.MAX_VALUE)
        }
    }
}
