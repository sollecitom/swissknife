package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import sollecitom.libs.swissknife.messaging.domain.message.Message

/**
 * What a message's lineage properties, its parent and originating IDs, give: a readable context, or a reason no version can ever read them, which makes the message a skip.
 * Rows L1 to L3 of the design's decoding table: a refused value (L1) or only one of the two IDs (L2) is unreadable; an unrecognised ID (L3) is readable, kept as text.
 */
internal sealed interface LineageReading {

    class Readable(val context: Message.Context) : LineageReading

    class Unreadable(val row: Row, val reason: String) : LineageReading

    enum class Row { L1, L2 }

    companion object {

        /** Reads the lineage from the raw [parent] and [originating] property values, either absent. */
        fun of(parent: String?, originating: String?): LineageReading {

            if ((parent == null) != (originating == null)) return Unreadable(Row.L2, "only one of the parent and originating IDs is present")
            if (parent == null || originating == null) return Readable(Message.Context())
            val parentId = when (val reading = SegmentPositionCodec.read(parent)) {
                is MessageIdReading.Refused -> return Unreadable(Row.L1, "parent ID: ${reading.reason}")
                is MessageIdReading.Recognised -> reading.id
                is MessageIdReading.Unrecognised -> reading.id
            }
            val originatingId = when (val reading = SegmentPositionCodec.read(originating)) {
                is MessageIdReading.Refused -> return Unreadable(Row.L1, "originating ID: ${reading.reason}")
                is MessageIdReading.Recognised -> reading.id
                is MessageIdReading.Unrecognised -> reading.id
            }
            return Readable(Message.Context(parentMessageId = parentId, originatingMessageId = originatingId))
        }
    }
}
