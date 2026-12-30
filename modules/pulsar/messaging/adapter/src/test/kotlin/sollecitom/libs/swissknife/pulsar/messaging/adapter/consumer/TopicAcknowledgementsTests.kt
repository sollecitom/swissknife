package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

/* Positions are strings naming segment and message ("A1" is segment A's first), so each vector reads as what it acknowledges. */
@TestInstance(PER_CLASS)
class TopicAcknowledgementsTests {

    @Test
    fun `a message's vector holds the latest consumed position of every segment, never one not consumed yet`() {

        val acknowledgements = TopicAcknowledgements<String>()

        val a1 = acknowledgements.consumed(segment = A, position = "A1")
        val b1 = acknowledgements.consumed(segment = B, position = "B1")
        val a2 = acknowledgements.consumed(segment = A, position = "A2")

        assertThat(a1.vector).containsExactly("A1")
        assertThat(b1.vector).containsExactly("A1", "B1")
        assertThat(a2.vector).containsExactly("A2", "B1")
    }

    @Test
    fun `a skip with nothing outstanding is acknowledged at once, with its own position`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val skip = acknowledgements.consumed(segment = A, position = "A1")

        assertThat(acknowledgements.skipped(skip)).isEqualTo(listOf("A1"))
    }

    @Test
    fun `a skip after an unacknowledged message is held, and released when that message is acknowledged`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        val skip = acknowledgements.consumed(segment = B, position = "B1")

        assertThat(acknowledgements.skipped(skip)).isNull()
        assertThat(acknowledgements.acknowledge(handed)).containsExactly(listOf("A1"), listOf("A1", "B1"))
        assertThat(acknowledgements.heldSkips).isEqualTo(0)
    }

    @Test
    fun `a held skip stays held while only earlier messages are acknowledged`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val first = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.consumed(segment = A, position = "A2").also(acknowledgements::handedOver)
        val skip = acknowledgements.consumed(segment = A, position = "A3")
        acknowledgements.skipped(skip)

        assertThat(acknowledgements.acknowledge(first)).containsExactly(listOf("A1"))
        assertThat(acknowledgements.heldSkips).isEqualTo(1)
    }

    @Test
    fun `a held skip covered by a later message's acknowledgement is dropped`() {

        val acknowledgements = TopicAcknowledgements<String>()
        acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))
        val later = acknowledgements.consumed(segment = A, position = "A3").also(acknowledgements::handedOver)

        assertThat(acknowledgements.acknowledge(later)).containsExactly(listOf("A3"))
        assertThat(acknowledgements.heldSkips).isEqualTo(0)
    }

    @Test
    fun `of consecutive skips held after one message, only the last is kept, and its vector covers the rest`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))
        acknowledgements.skipped(acknowledgements.consumed(segment = B, position = "B1"))

        assertThat(acknowledgements.heldSkips).isEqualTo(1)
        assertThat(acknowledgements.acknowledge(handed)).containsExactly(listOf("A1"), listOf("A2", "B1"))
    }

    @Test
    fun `skips held after different messages are each kept, and each released by its own message`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val first = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))
        val second = acknowledgements.consumed(segment = A, position = "A3").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = B, position = "B1"))

        assertThat(acknowledgements.heldSkips).isEqualTo(2)
        assertThat(acknowledgements.acknowledge(first)).containsExactly(listOf("A1"), listOf("A2"))
        assertThat(acknowledgements.acknowledge(second)).containsExactly(listOf("A3"), listOf("A3", "B1"))
    }

    @Test
    fun `an acknowledgement that failed to send plans the same vectors again, and releases nothing until it's sent`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = B, position = "B1"))

        val failed = acknowledgements.acknowledging(handed)
        val retried = acknowledgements.acknowledging(handed)

        assertThat(retried.vectors).isEqualTo(failed.vectors)
        assertThat(acknowledgements.heldSkips).isEqualTo(1)
        assertThat(acknowledgements.skipped(acknowledgements.consumed(segment = B, position = "B2"))).isNull()
    }

    @Test
    fun `a segment whose latest position is acknowledged leaves the vectors`() {

        val acknowledgements = TopicAcknowledgements<String>()
        acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        val b1 = acknowledgements.consumed(segment = B, position = "B1").also(acknowledgements::handedOver)

        acknowledgements.acknowledge(b1)
        val b2 = acknowledgements.consumed(segment = B, position = "B2")

        assertThat(acknowledgements.segmentsTracked).isEqualTo(1)
        assertThat(b2.vector).containsExactly("B2")
    }

    @Test
    fun `a segment with a position consumed after the one acknowledged stays in the vectors`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val a1 = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.consumed(segment = A, position = "A2").also(acknowledgements::handedOver)

        acknowledgements.acknowledge(a1)

        assertThat(acknowledgements.segmentsTracked).isEqualTo(1)
        assertThat(acknowledgements.consumed(segment = B, position = "B1").vector).containsExactly("A2", "B1")
    }

    @Test
    fun `a skip sent at once takes its segments out of the vectors`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val skip = acknowledgements.consumed(segment = A, position = "A1")

        acknowledgements.skipped(skip)
        acknowledgements.skipSent(skip)

        assertThat(acknowledgements.segmentsTracked).isEqualTo(0)
    }

    @Test
    fun `a skip once everything handed over is acknowledged goes at once`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.acknowledge(handed)

        assertThat(acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))).isEqualTo(listOf("A2"))
    }

    @Test
    fun `acknowledging a message already covered sends nothing`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val first = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        val second = acknowledgements.consumed(segment = A, position = "A2").also(acknowledgements::handedOver)
        acknowledgements.acknowledge(second)

        assertThat(acknowledgements.acknowledge(first)).isEmpty()
    }

    private fun TopicAcknowledgements<String>.acknowledge(message: Consumed<String>): List<List<String>> = acknowledging(message).also(::acknowledged).vectors

    private companion object {
        const val A = 0L
        const val B = 1L
    }
}
