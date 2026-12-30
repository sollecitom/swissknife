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
        assertThat(acknowledgements.acknowledged(handed)).containsExactly(listOf("A1"), listOf("A1", "B1"))
        assertThat(acknowledgements.heldSkips).isEqualTo(0)
    }

    @Test
    fun `a held skip stays held while only earlier messages are acknowledged`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val first = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.consumed(segment = A, position = "A2").also(acknowledgements::handedOver)
        val skip = acknowledgements.consumed(segment = A, position = "A3")
        acknowledgements.skipped(skip)

        assertThat(acknowledgements.acknowledged(first)).containsExactly(listOf("A1"))
        assertThat(acknowledgements.heldSkips).isEqualTo(1)
    }

    @Test
    fun `a held skip covered by a later message's acknowledgement is dropped`() {

        val acknowledgements = TopicAcknowledgements<String>()
        acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))
        val later = acknowledgements.consumed(segment = A, position = "A3").also(acknowledgements::handedOver)

        assertThat(acknowledgements.acknowledged(later)).containsExactly(listOf("A3"))
        assertThat(acknowledgements.heldSkips).isEqualTo(0)
    }

    @Test
    fun `consecutive held skips are released together, in order`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))
        acknowledgements.skipped(acknowledgements.consumed(segment = B, position = "B1"))

        assertThat(acknowledgements.acknowledged(handed)).containsExactly(listOf("A1"), listOf("A2"), listOf("A2", "B1"))
    }

    @Test
    fun `a skip once everything handed over is acknowledged goes at once`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val handed = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        acknowledgements.acknowledged(handed)

        assertThat(acknowledgements.skipped(acknowledgements.consumed(segment = A, position = "A2"))).isEqualTo(listOf("A2"))
    }

    @Test
    fun `acknowledging a message already covered sends nothing`() {

        val acknowledgements = TopicAcknowledgements<String>()
        val first = acknowledgements.consumed(segment = A, position = "A1").also(acknowledgements::handedOver)
        val second = acknowledgements.consumed(segment = A, position = "A2").also(acknowledgements::handedOver)
        acknowledgements.acknowledged(second)

        assertThat(acknowledgements.acknowledged(first)).isEmpty()
    }

    private companion object {
        const val A = 0L
        const val B = 1L
    }
}
