package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isEmpty
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssigned
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.PulsarClientUnsupported
import sollecitom.libs.swissknife.pulsar.messaging.internals.AssignedSegment
import sollecitom.libs.swissknife.pulsar.messaging.internals.AssignmentWatch
import sollecitom.libs.swissknife.pulsar.messaging.internals.ImplementsPulsarInternals
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.SegmentHolder
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.concurrent.thread

/* The reporting rules a broker can't stage on demand: a stop racing a hand-over, a watch that breaks, an event emitted while another thread reports. */
@TestInstance(PER_CLASS)
class PartitionAssignmentsTests {

    @Test
    fun `once the consumer stopped, a message is refused rather than handed over after its partition was unassigned`() {

        val reported = Reported()
        val assignments = reported.assignments()
        assignments.handingOver(segment = 0, sequence = 1)

        assignments.stopped()
        val attempt = catchingFailures { assignments.handingOver(segment = 0, sequence = 2) }

        assertThat(attempt).failedThrowing<ClosedReceiveChannelException>()
        assertThat(reported.events).containsExactly("assigned 0", "unassigned 0")
    }

    @Test
    fun `stopping after the watch broke unassigns every partition still held`() {

        val reported = Reported()
        val assignments = reported.assignments()
        val watch = ScriptedWatch(Reached.Applied(listOf(AssignedSegment(id = 0, whole = true), AssignedSegment(id = 1, whole = true))), Reached.Refused(IllegalStateException("v5 moved its assignment")))
        assignments.watching(watch)

        assignments.changed()
        assignments.stopped()

        assertThat(reported.failures.single()).isInstanceOf<PulsarClientUnsupported>()
        assertThat(reported.events).containsExactly("assigned 0", "assigned 1", "unassigned 0", "unassigned 1")
    }

    @Test
    fun `after the watch broke, a message is refused with the failure that broke it`() {

        val reported = Reported()
        val assignments = reported.assignments()
        assignments.watching(ScriptedWatch(Reached.Refused(IllegalStateException("v5 moved its assignment"))))

        val attempt = catchingFailures { assignments.handingOver(segment = 0, sequence = 1) }

        assertThat(attempt.exceptionOrNull()).isSameInstanceAs(reported.failures.single())
        assertThat(reported.events).containsExactly()
    }

    @Test
    fun `events are emitted outside the lock, so another thread can report meanwhile`() {

        val otherThreadReported = CountDownLatch(1)
        lateinit var assignments: PartitionAssignments
        assignments = PartitionAssignments(TOPIC, CONSUMER, emit = { thread { assignments.check(); otherThreadReported.countDown() }; otherThreadReported.await(5, SECONDS) }, fail = {})

        assignments.handingOver(segment = 0, sequence = 1)

        assertThat(otherThreadReported.count).isEqualTo(0L)
    }

    @Test
    fun `events come in the order the steps ran, each step's out before it returns`() {

        val reported = Reported()
        val assignments = reported.assignments()

        assignments.handingOver(segment = 0, sequence = 1)
        val afterFirst = reported.events.toList()
        assignments.handingOver(segment = 1, sequence = 2)
        assignments.acknowledged(sequence = 2)

        assertThat(afterFirst).containsExactly("assigned 0")
        assertThat(reported.events).containsExactly("assigned 0", "assigned 1", "unassigned 0", "unassigned 1")
        assertThat(reported.failures).isEmpty()
    }

    private class Reported {

        val events = mutableListOf<String>()
        val failures = mutableListOf<RuntimeException>()

        fun assignments() = PartitionAssignments(TOPIC, CONSUMER, emit = { events += it.described() }, fail = { failures += it })

        private fun PartitionAssignmentChange.described() = "${if (this is PartitionAssigned) "assigned" else "unassigned"} ${topicPartition.partition.id}"
    }

    /* Answers current() from [readings] in turn, repeating the last; holds no segment consumers, so a release waits only on acknowledgements. */
    @OptIn(ImplementsPulsarInternals::class)
    private class ScriptedWatch(private vararg val readings: Reached<List<AssignedSegment>>) : AssignmentWatch {

        private var read = 0

        override fun current() = readings[minOf(read++, readings.lastIndex)]

        override fun holder(segment: Long): Reached<SegmentHolder?> = Reached.Applied(null)

        override fun released(holder: SegmentHolder): Reached<Boolean> = Reached.Applied(true)

        override fun stillReading(holder: SegmentHolder): Reached<Boolean> = Reached.Applied(false)
    }

    private companion object {
        val TOPIC = Topic.scalable(Name("orders"))
        const val CONSUMER = "consumer"
    }
}
