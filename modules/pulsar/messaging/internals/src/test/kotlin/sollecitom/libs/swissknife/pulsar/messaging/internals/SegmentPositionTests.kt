package sollecitom.libs.swissknife.pulsar.messaging.internals

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.prop
import org.apache.pulsar.client.api.v5.MessageId
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.config.MemorySize
import org.apache.pulsar.client.impl.BatchMessageIdImpl
import org.apache.pulsar.client.impl.MessageIdImpl
import org.apache.pulsar.client.impl.v5.MessageIdV5
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.nio.ByteBuffer

/* Pulsar's own v5 IDs, built here without a broker, framed and read; and the header refusals, which mean Pulsar's layout changed. */
@TestInstance(PER_CLASS)
class SegmentPositionTests {

    @Test
    fun `a plain message's position`() {

        val id = MessageIdV5(MessageIdImpl(12, 34, -1), 5)

        assertThat(id.segmentPosition()).isAppliedAs(SegmentPosition(segment = 5, ledger = 12, entry = 34, batchIndex = -1))
    }

    @Test
    fun `a batched message's position keeps its batch index`() {

        val id = MessageIdV5(BatchMessageIdImpl(12, 34, -1, 7), 5)

        assertThat(id.segmentPosition()).isAppliedAs(SegmentPosition(segment = 5, ledger = 12, entry = 34, batchIndex = 7))
    }

    @Test
    fun `an ID shorter than its header is refused`() {

        assertThat(StandIn(ByteArray(11)).segmentPosition()).isInstanceOf<Reached.Refused>()
    }

    @Test
    fun `an ID declaring more position bytes than it holds is refused`() {

        val bytes = ByteBuffer.allocate(12 + 4).putLong(5).putInt(5).putInt(0).array()

        assertThat(StandIn(bytes).segmentPosition()).isInstanceOf<Reached.Refused>()
    }

    @Test
    fun `an ID declaring a negative length is refused`() {

        val bytes = ByteBuffer.allocate(12).putLong(5).putInt(-1).array()

        assertThat(StandIn(bytes).segmentPosition()).isInstanceOf<Reached.Refused>()
    }

    @Test
    fun `position bytes v4 can't read are refused`() {

        val bytes = ByteBuffer.allocate(12 + 3).putLong(5).putInt(3).put(byteArrayOf(-1, -1, -1)).array()

        assertThat(StandIn(bytes).segmentPosition()).isInstanceOf<Reached.Refused>()
    }

    @Test
    fun `a negative segment is refused`() {

        val v4 = MessageIdImpl(12, 34, -1).toByteArray()
        val bytes = ByteBuffer.allocate(12 + v4.size).putLong(-1).putInt(v4.size).put(v4).array()

        assertThat(StandIn(bytes).segmentPosition()).isInstanceOf<Reached.Refused>()
    }

    @Test
    fun `the message size limit a client was built with is read back`() {

        PulsarClient.builder().serviceUrl(UNREACHABLE).maxMessageUncompressedSize(MemorySize.ofBytes(1234)).build().use { client ->

            assertThat(client.messageSizeLimit()).isInstanceOf<Reached.Applied<Long?>>().prop(Reached.Applied<Long?>::value).isEqualTo(1234L)
        }
    }

    @Test
    fun `a client built without a message size limit has none`() {

        PulsarClient.builder().serviceUrl(UNREACHABLE).build().use { client ->

            assertThat(client.messageSizeLimit()).isInstanceOf<Reached.Applied<Long?>>().prop(Reached.Applied<Long?>::value).isNull()
        }
    }

    private fun assertk.Assert<Reached<SegmentPosition>>.isAppliedAs(expected: SegmentPosition) = isInstanceOf<Reached.Applied<SegmentPosition>>().prop(Reached.Applied<SegmentPosition>::value).isEqualTo(expected)

    /* A v5 ID with whatever bytes a changed Pulsar layout might give. */
    private class StandIn(private val bytes: ByteArray) : MessageId {
        override fun toByteArray() = bytes
        override fun compareTo(other: MessageId) = 0
    }

    private companion object {
        // Nothing listens on port 1: building a client never connects.
        const val UNREACHABLE = "pulsar://localhost:1"
    }
}
