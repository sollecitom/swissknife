package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

/**
 * One topic's acknowledgement bookkeeping, in the order its messages were consumed, whether handed over or skipped. It builds each message's acknowledgement vector from what
 * was consumed, never from Pulsar's own vector, which can name a message still queued; and it holds a skip until acknowledging it can't cover a message the caller hasn't
 * acknowledged yet. An acknowledgement is planned, sent, and only then recorded, so one that fails to send can be tried again. What it keeps is bounded by what's outstanding: a
 * segment leaves the vectors once its latest consumed position is acknowledged, and only the last skip held after each handed-over message is kept, since vectors only move
 * forward and the last covers the rest. Not thread-safe: its owner serialises calls.
 */
internal class TopicAcknowledgements<POSITION : Any> {

    private val latestBySegment = LinkedHashMap<Long, POSITION>()
    private val held = ArrayDeque<HeldSkip<POSITION>>()
    private var nextSequence = 1L
    private var lastHandedOver = 0L
    private var lastAcknowledged = 0L

    /** Records a message consumed from [segment] at [position], and gives it its place in the order and its vector: the latest position consumed from every segment, this one included. */
    fun consumed(segment: Long, position: POSITION): Consumed<POSITION> {

        latestBySegment[segment] = position
        return Consumed(sequence = nextSequence++, vector = latestBySegment.values.toList())
    }

    /** Records that [message] was handed over to the caller. Recording it again, or after a later one, changes nothing. */
    fun handedOver(message: Consumed<POSITION>) {
        lastHandedOver = maxOf(lastHandedOver, message.sequence)
    }

    /**
     * Records that [message] was skipped, and gives the vector to acknowledge it with now, or null when it's held: some message handed over before it isn't acknowledged yet,
     * and acknowledging the skip would cover it. A held skip is released when the last message handed over before it is acknowledged; it replaces a skip already held after
     * that same message, whose vector its own covers. A skip acknowledged now is recorded only once it's sent, through [acknowledged] with [skipSent].
     */
    fun skipped(message: Consumed<POSITION>): List<POSITION>? {

        if (lastHandedOver <= lastAcknowledged) return message.vector
        if (held.lastOrNull()?.message?.sequence == message.sequence) return null
        if (held.lastOrNull()?.after == lastHandedOver) held.removeLast()
        held.addLast(HeldSkip(message, after = lastHandedOver))
        return null
    }

    /**
     * Plans the acknowledgement of [message] by the caller: the vectors to send, in order, the message's own and then that of the held skip it releases. A held skip before
     * [message] is covered by its cumulative acknowledgement and dropped. A message already covered plans nothing. Nothing is recorded until [acknowledged] commits the plan.
     */
    fun acknowledging(message: Consumed<POSITION>): Acknowledging<POSITION> {

        if (message.sequence <= lastAcknowledged) return Acknowledging(sequence = lastAcknowledged, settledSkips = 0, vectors = emptyList())
        val covered = held.count { it.message.sequence < message.sequence }
        val released = held.drop(covered).takeWhile { it.after == message.sequence }
        return Acknowledging(sequence = message.sequence, settledSkips = covered + released.size, vectors = listOf(message.vector) + released.map { it.message.vector })
    }

    /** Records [plan] as sent: the message is acknowledged, the skips it settled are gone, and every segment whose latest consumed position it acknowledged leaves the vectors. */
    fun acknowledged(plan: Acknowledging<POSITION>) {

        lastAcknowledged = maxOf(lastAcknowledged, plan.sequence)
        repeat(plan.settledSkips) { held.removeFirst() }
        forgetAcknowledged(plan.vectors)
    }

    /** Records that the vector [skipped] gave for [message] at once was sent. */
    fun skipSent(message: Consumed<POSITION>) = forgetAcknowledged(listOf(message.vector))

    /** How many skips are held, waiting for an acknowledgement. */
    val heldSkips: Int get() = held.size

    /** How many segments the vectors still name: those whose latest consumed position isn't acknowledged yet. */
    val segmentsTracked: Int get() = latestBySegment.size

    private fun forgetAcknowledged(vectors: List<List<POSITION>>) {

        val acknowledged = vectors.flatten().toSet()
        latestBySegment.values.removeAll(acknowledged)
    }

    private class HeldSkip<POSITION : Any>(val message: Consumed<POSITION>, val after: Long)
}

/** A consumed message's place in its topic's order, and the vector that acknowledges it and everything consumed before it. */
internal class Consumed<out POSITION : Any>(val sequence: Long, val vector: List<POSITION>)

/** A planned acknowledgement: the [vectors] to send, in order, and what sending them settles. */
internal class Acknowledging<POSITION : Any>(val sequence: Long, val settledSkips: Int, val vectors: List<List<POSITION>>)
