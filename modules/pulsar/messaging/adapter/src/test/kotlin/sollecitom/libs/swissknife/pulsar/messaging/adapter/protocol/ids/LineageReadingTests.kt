package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

@TestInstance(PER_CLASS)
class LineageReadingTests {

    private val parent = SegmentPositionCodec.write(PulsarMessageId(Topic.parse("topic://t/n/orders"), segment = 1, ledger = 2, entry = 3, batchIndex = -1))
    private val originating = SegmentPositionCodec.write(PulsarMessageId(Topic.parse("topic://t/n/orders"), segment = 1, ledger = 2, entry = 1, batchIndex = -1))
    private val later = "-:TOPIC:topic://t/n/orders-:ID:segment-position.2:anything"

    @Test
    fun `no lineage reads as an originating message`() {

        assertThat(LineageReading.of(parent = null, originating = null)).isInstanceOf<LineageReading.Readable>().prop(LineageReading.Readable::context).isEqualTo(Message.Context())
    }

    @Test
    fun `a refused ID makes the lineage unreadable (row L1)`() {

        assertThat(LineageReading.of(parent = "broken", originating = originating)).isInstanceOf<LineageReading.Unreadable>().prop(LineageReading.Unreadable::row).isEqualTo(LineageReading.Row.L1)
        assertThat(LineageReading.of(parent = parent, originating = "broken")).isInstanceOf<LineageReading.Unreadable>().prop(LineageReading.Unreadable::row).isEqualTo(LineageReading.Row.L1)
    }

    @Test
    fun `only one of the two IDs makes the lineage unreadable (row L2)`() {

        assertThat(LineageReading.of(parent = parent, originating = null)).isInstanceOf<LineageReading.Unreadable>().prop(LineageReading.Unreadable::row).isEqualTo(LineageReading.Row.L2)
        assertThat(LineageReading.of(parent = null, originating = originating)).isInstanceOf<LineageReading.Unreadable>().prop(LineageReading.Unreadable::row).isEqualTo(LineageReading.Row.L2)
    }

    @Test
    fun `an unrecognised ID is readable, kept as text (row L3)`() {

        val reading = LineageReading.of(parent = later, originating = originating)

        assertThat(reading).isInstanceOf<LineageReading.Readable>().prop(LineageReading.Readable::context).transform { it.parentMessageId }.isNotNull().isInstanceOf<UnrecognisedMessageId>().prop(UnrecognisedMessageId::text).isEqualTo(later)
        assertThat((reading as LineageReading.Readable).context.parentMessageId?.partition).isNull()
    }
}
