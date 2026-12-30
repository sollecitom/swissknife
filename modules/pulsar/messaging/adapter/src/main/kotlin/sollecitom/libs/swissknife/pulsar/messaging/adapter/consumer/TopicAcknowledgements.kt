package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

/**
 * One topic's acknowledgement bookkeeping, in the order its messages were consumed, whether handed over or skipped. It builds each message's acknowledgement vector from what
 * was consumed, never from Pulsar's own vector, which can name a message still queued; and it holds a skip until acknowledging it can't cover a message the caller hasn't
 * acknowledged yet. Not thread-safe: its owner serialises calls.
 */
internal class TopicAcknowledgements<POSITION : Any> {

    private val latestBySegment = LinkedHashMap<Long, POSITION>()
    private val held = ArrayDeque<Consumed<POSITION>>()
    private val heldAfter = HashMap<Long, Long>()
    private var nextSequence = 1L
    private var lastHandedOver = 0L
    private var lastAcknowledged = 0L

    /** Records a message consumed from [segment] at [position], and gives it its place in the order and its vector: the latest position consumed from every segment, this one included. */
    fun consumed(segment: Long, position: POSITION): Consumed<POSITION> {

        latestBySegment[segment] = position
        return Consumed(sequence = nextSequence++, vector = latestBySegment.values.toList())
    }

    /** Records that [message] was handed over to the caller. */
    fun handedOver(message: Consumed<POSITION>) {
        lastHandedOver = message.sequence
    }

    /**
     * Records that [message] was skipped, and gives the vector to acknowledge it with now, or null when it's held: some message handed over before it isn't acknowledged yet,
     * and acknowledging the skip would cover it. A held skip is released when the last message handed over before it is acknowledged.
     */
    fun skipped(message: Consumed<POSITION>): List<POSITION>? {

        if (lastHandedOver <= lastAcknowledged) return message.vector
        held.addLast(message)
        heldAfter[message.sequence] = lastHandedOver
        return null
    }

    /**
     * Records that the caller acknowledged [message], and gives the vectors to acknowledge, in order: the message's own, then those of the held skips it releases. A held skip
     * before [message] is covered by its cumulative acknowledgement and dropped. Acknowledging a message already covered gives nothing.
     */
    fun acknowledged(message: Consumed<POSITION>): List<List<POSITION>> {

        if (message.sequence <= lastAcknowledged) return emptyList()
        lastAcknowledged = message.sequence
        val vectors = mutableListOf(message.vector)
        while (held.isNotEmpty() && held.first().sequence < message.sequence) heldAfter.remove(held.removeFirst().sequence)
        while (held.isNotEmpty() && heldAfter[held.first().sequence] == message.sequence) {
            val released = held.removeFirst()
            heldAfter.remove(released.sequence)
            vectors += released.vector
        }
        return vectors
    }

    /** How many skips are held, waiting for an acknowledgement. */
    val heldSkips: Int get() = held.size
}

/** A consumed message's place in its topic's order, and the vector that acknowledges it and everything consumed before it. */
internal class Consumed<out POSITION : Any>(val sequence: Long, val vector: List<POSITION>)
