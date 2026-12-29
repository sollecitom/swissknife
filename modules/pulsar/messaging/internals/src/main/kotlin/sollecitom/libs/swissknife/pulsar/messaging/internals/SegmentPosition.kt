package sollecitom.libs.swissknife.pulsar.messaging.internals

import org.apache.pulsar.client.api.MessageIdAdv
import java.nio.ByteBuffer
import org.apache.pulsar.client.api.MessageId as V4MessageId
import org.apache.pulsar.client.api.v5.MessageId

/** Where a message sits on a scalable topic: its [segment], the [ledger] and [entry] that store it, and its [batchIndex] within the entry (-1 when it isn't batched). Equal when every field is. */
class SegmentPosition(val segment: Long, val ledger: Long, val entry: Long, val batchIndex: Int) {

    override fun equals(other: Any?) = this === other || other is SegmentPosition && segment == other.segment && ledger == other.ledger && entry == other.entry && batchIndex == other.batchIndex

    override fun hashCode() = 31 * (31 * (31 * segment.hashCode() + ledger.hashCode()) + entry.hashCode()) + batchIndex

    override fun toString() = "SegmentPosition(segment: $segment, ledger: $ledger, entry: $entry, batch: $batchIndex)"
}

/**
 * Where the message this v5 ID names sits. Pulsar's v5 ID serialises as its segment (8 bytes), the length of the v4 ID's bytes (4 bytes), those bytes, then its position vector;
 * only that header is framed here, checking the length against the bytes left, and the v4 ID's own public parser reads the rest. A chunked message's ID gives its last chunk's
 * position, as Pulsar does. Refused when the header doesn't frame, v4 refuses the bytes, or a field is out of range: Pulsar's layout changed, and the caller fails closed.
 */
fun MessageId.segmentPosition(): Reached<SegmentPosition> = reaching { toByteArray().framedSegmentPosition() }

internal fun ByteArray.framedSegmentPosition(): SegmentPosition {

    val bytes = ByteBuffer.wrap(this)
    require(bytes.remaining() >= HEADER_BYTES) { "A v5 message ID of $size bytes is shorter than its $HEADER_BYTES-byte header" }
    val segment = bytes.getLong()
    val length = bytes.getInt()
    require(length in 0..bytes.remaining()) { "A v5 message ID declares $length bytes of position, with ${bytes.remaining()} left" }
    val position = ByteArray(length).also(bytes::get)
    val v4 = V4MessageId.fromByteArray(position) as? MessageIdAdv ?: error("A v5 message ID's position isn't a v4 MessageIdAdv")
    require(segment >= 0) { "A segment is never negative: $segment" }
    require(v4.ledgerId >= 0) { "A ledger is never negative: ${v4.ledgerId}" }
    require(v4.entryId >= 0) { "An entry is never negative: ${v4.entryId}" }
    require(v4.batchIndex >= NOT_BATCHED) { "A batch index is at least $NOT_BATCHED: ${v4.batchIndex}" }
    return SegmentPosition(segment = segment, ledger = v4.ledgerId, entry = v4.entryId, batchIndex = v4.batchIndex)
}

private const val HEADER_BYTES = Long.SIZE_BYTES + Int.SIZE_BYTES
private const val NOT_BATCHED = -1
