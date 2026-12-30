package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

/**
 * The IDs a topic's consumer has consumed this session, per segment, to drop exact repeats: Pulsar's segment consumers can deliver a message again after reconnecting. Only an
 * exact repeat is dropped; a watermark would drop a shared segment's moved messages, or swallow a cursor rewind. It keeps the last [idsPerSegment] IDs of each segment, and the
 * [segments] segments that delivered most recently, evicting the one that delivered least recently, so a consumer holding more segments than that loses dedup, never data.
 * Not thread-safe: its owner serialises calls.
 */
internal class HandedOverIds<ID : Any>(private val idsPerSegment: Int = DEFAULT_IDS_PER_SEGMENT, private val segments: Int = DEFAULT_SEGMENTS) {

    private val bySegment = object : LinkedHashMap<Long, LinkedHashSet<ID>>(INITIAL_CAPACITY, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, LinkedHashSet<ID>>) = size > segments
    }

    /** Records [id] as consumed from [segment]; false when it was already consumed this session, within the window. */
    fun firstTime(segment: Long, id: ID): Boolean {

        val ids = bySegment.getOrPut(segment) { LinkedHashSet() }
        if (!ids.add(id)) return false
        if (ids.size > idsPerSegment) ids.remove(ids.first())
        return true
    }

    /** How many segments' IDs are kept. */
    val segmentsTracked: Int get() = bySegment.size

    companion object {
        /** Many times what a segment's receive queues can hold: 10 in its queue, and 10 plus one per segment in v5's buffer. */
        const val DEFAULT_IDS_PER_SEGMENT = 2_000
        /** Splits keep adding segments over a consumer's life; this bounds a topic consumer at 128,000 IDs, a few megabytes. */
        const val DEFAULT_SEGMENTS = 64
        private const val INITIAL_CAPACITY = 16
        private const val LOAD_FACTOR = 0.75f
    }
}
