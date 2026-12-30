package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import sollecitom.libs.swissknife.messaging.domain.text.OutsideText
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.KeepsUnrecognisedTopicKinds
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import java.nio.ByteBuffer

/**
 * Writes and reads message IDs as text, for the lineage properties.
 *
 * The envelope is fixed for ever: `-:TOPIC:<topic>-:ID:<marker>:<payload>`. It starts with `-:TOPIC:`, exactly once; the topic runs to the first `-:ID:`, and topics can't
 * contain either separator; the rest contains no further `-:ID:`, and a rest with no colon, or none at all, is a format this version doesn't know. The topic's grammar is part
 * of the envelope, frozen with it. Formats evolve only by adding markers, so any version tells a broken envelope (refused) from a format it
 * doesn't know (unrecognised, kept as text). The one marker today is `segment-position.1`: a payload of the segment, ledger and entry (int64 each) and the batch index (int32),
 * big-endian, 28 bytes, written as exactly 56 lower-case hexadecimal digits.
 */
internal object SegmentPositionCodec {

    const val TOPIC_SEPARATOR = "-:TOPIC:"
    const val ID_SEPARATOR = "-:ID:"
    const val MARKER = "segment-position.1"
    private const val MARKER_SEPARATOR = ':'
    private const val PAYLOAD_BYTES = 3 * Long.SIZE_BYTES + Int.SIZE_BYTES
    private const val PAYLOAD_DIGITS = 2 * PAYLOAD_BYTES
    private val lowerCaseHexDigits = ('0'..'9') + ('a'..'f')

    /** The text of [id]: an [UnrecognisedMessageId] is written verbatim, never wrapped in a new envelope. Refuses an ID of any other kind. */
    fun write(id: Message.Id): String = when (id) {
        is PulsarMessageId -> "$TOPIC_SEPARATOR${id.topic.fullName.value}$ID_SEPARATOR$MARKER$MARKER_SEPARATOR${id.payload().toHexString()}"
        is UnrecognisedMessageId -> id.text
        else -> throw IllegalArgumentException("Cannot write a message ID of kind ${id::class.java.name}")
    }

    /** Reads [value], never throwing: recognised, unrecognised (kept as text), or refused, naming what's broken. */
    @OptIn(KeepsUnrecognisedTopicKinds::class)
    fun read(value: String): MessageIdReading {

        if (!value.startsWith(TOPIC_SEPARATOR)) return refused("it doesn't start with $TOPIC_SEPARATOR", value)
        if (value.indexOf(TOPIC_SEPARATOR, startIndex = TOPIC_SEPARATOR.length) >= 0) return refused("it contains $TOPIC_SEPARATOR more than once", value)
        val idSeparatorIndex = value.indexOf(ID_SEPARATOR, startIndex = TOPIC_SEPARATOR.length)
        if (idSeparatorIndex < 0) return refused("it has no $ID_SEPARATOR", value)
        val rest = value.substring(idSeparatorIndex + ID_SEPARATOR.length)
        if (ID_SEPARATOR in rest) return refused("it contains $ID_SEPARATOR more than once", value)
        val topicText = value.substring(TOPIC_SEPARATOR.length, idSeparatorIndex)
        val topic = catchingFailures { Topic.parse(topicText, unrecognisedKinds = Topic.UnrecognisedKinds.Keep) }.getOrElse { return refused("its topic doesn't parse", value) }
        val marker = rest.substringBefore(MARKER_SEPARATOR, missingDelimiterValue = rest)
        val payload = rest.substringAfter(MARKER_SEPARATOR, missingDelimiterValue = "")
        val id = if (marker == MARKER) payload.positionOn(topic) else null
        return if (id != null) MessageIdReading.Recognised(id) else MessageIdReading.Unrecognised(UnrecognisedMessageId(topic, value))
    }

    private fun PulsarMessageId.payload(): ByteArray = ByteBuffer.allocate(PAYLOAD_BYTES).putLong(segment).putLong(ledger).putLong(entry).putInt(batchIndex).array()

    private fun String.positionOn(topic: Topic): PulsarMessageId? {

        if (length != PAYLOAD_DIGITS || any { it !in lowerCaseHexDigits }) return null
        val bytes = ByteBuffer.wrap(hexToByteArray())
        val segment = bytes.getLong()
        val ledger = bytes.getLong()
        val entry = bytes.getLong()
        val batchIndex = bytes.getInt()
        if (segment < 0 || ledger < 0 || entry < 0 || batchIndex < PulsarMessageId.NOT_BATCHED) return null
        return PulsarMessageId(topic = topic, segment = segment, ledger = ledger, entry = entry, batchIndex = batchIndex)
    }

    private fun refused(reason: String, value: String) = MessageIdReading.Refused("Message ID refused: $reason: ${OutsideText.forLogs(value)}")
}
