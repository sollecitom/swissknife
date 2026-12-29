package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.prop
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import kotlin.random.Random

@TestInstance(PER_CLASS)
class SegmentPositionCodecTests {

    private val topic = Topic.parse("topic://tenant/namespace/orders")
    private val id = PulsarMessageId(topic = topic, segment = 3, ledger = 17, entry = 42, batchIndex = -1)
    private val pinned = "-:TOPIC:topic://tenant/namespace/orders-:ID:segment-position.1:00000000000000030000000000000011000000000000002affffffff"

    @Nested
    @TestInstance(PER_CLASS)
    inner class Recognised {

        @Test
        fun `an ID is written as its pinned text`() {

            assertThat(SegmentPositionCodec.write(id)).isEqualTo(pinned)
        }

        @Test
        fun `the pinned text reads back as the ID`() {

            assertThat(SegmentPositionCodec.read(pinned)).isInstanceOf<MessageIdReading.Recognised>().prop(MessageIdReading.Recognised::id).isEqualTo(id)
        }

        @Test
        fun `every field reads back at the edges of its range`() {

            val edges = listOf(
                PulsarMessageId(topic, segment = 0, ledger = 0, entry = 0, batchIndex = -1),
                PulsarMessageId(topic, segment = Long.MAX_VALUE, ledger = Long.MAX_VALUE, entry = Long.MAX_VALUE, batchIndex = Int.MAX_VALUE),
                PulsarMessageId(Topic.persistent(Name("orders")), segment = 1, ledger = 2, entry = 3, batchIndex = 0),
            )

            edges.forEach { edge -> assertThat(SegmentPositionCodec.read(SegmentPositionCodec.write(edge))).isInstanceOf<MessageIdReading.Recognised>().prop(MessageIdReading.Recognised::id).isEqualTo(edge) }
        }

        @Test
        fun `its partition is its segment`() {

            assertThat(id.partition).isEqualTo(Topic.Partition.of(3))
        }

        @Test
        fun `IDs order by ledger, entry, segment, batch index, then topic`() {

            val ordered = listOf(
                PulsarMessageId(topic, segment = 9, ledger = 1, entry = 9, batchIndex = 9),
                PulsarMessageId(topic, segment = 9, ledger = 2, entry = 1, batchIndex = 9),
                PulsarMessageId(topic, segment = 1, ledger = 2, entry = 2, batchIndex = 9),
                PulsarMessageId(topic, segment = 2, ledger = 2, entry = 2, batchIndex = -1),
                PulsarMessageId(topic, segment = 2, ledger = 2, entry = 2, batchIndex = 0),
                PulsarMessageId(Topic.parse("topic://tenant/namespace/payments"), segment = 2, ledger = 2, entry = 2, batchIndex = 0),
            )

            ordered.zipWithNext().forEach { (smaller, larger) -> assertThat(smaller.compareTo(larger)).isLessThan(0) }
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Unrecognised {

        private val envelope = "-:TOPIC:topic://tenant/namespace/orders-:ID:"
        private val validPayload = "00000000000000030000000000000011000000000000002affffffff"

        @Test
        fun `a well-formed envelope this version can't read is kept as text and written back byte for byte`() {

            val values = listOf(
                "${envelope}segment-position.2:$validPayload",
                "${envelope}segment-position.1",
                "${envelope}segment-position.1:${validPayload.dropLast(1)}",
                "${envelope}segment-position.1:${validPayload}0",
                "${envelope}segment-position.1:${validPayload.uppercase()}",
                "${envelope}segment-position.1:${validPayload.dropLast(1)}g",
                "${envelope}",
                "-:TOPIC:future://tenant/namespace/orders-:ID:segment-position.2:$validPayload",
            )

            values.forEach { value ->

                val reading = SegmentPositionCodec.read(value)

                assertThat(reading).isInstanceOf<MessageIdReading.Unrecognised>().prop(MessageIdReading.Unrecognised::id).prop(UnrecognisedMessageId::text).isEqualTo(value)
                assertThat(SegmentPositionCodec.write((reading as MessageIdReading.Unrecognised).id)).isEqualTo(value)
            }
        }

        @Test
        fun `a topic of an unknown kind keeps its protocol`() {

            val reading = SegmentPositionCodec.read("-:TOPIC:future://tenant/namespace/orders-:ID:segment-position.2:$validPayload")

            assertThat(reading).isInstanceOf<MessageIdReading.Unrecognised>().prop(MessageIdReading.Unrecognised::id).prop(UnrecognisedMessageId::topic).prop(Topic::protocol).isEqualTo(Name("future"))
        }

        @Test
        fun `a known marker on a topic of an unknown kind is still a recognised position, written back byte for byte`() {

            val value = "-:TOPIC:future://tenant/namespace/orders-:ID:segment-position.1:$validPayload"

            val reading = SegmentPositionCodec.read(value)

            assertThat(reading).isInstanceOf<MessageIdReading.Recognised>().prop(MessageIdReading.Recognised::id).prop(PulsarMessageId::topic).prop(Topic::kind).isInstanceOf<Topic.Kind.Unrecognised>()
            assertThat(SegmentPositionCodec.write((reading as MessageIdReading.Recognised).id)).isEqualTo(value)
        }

        @Test
        fun `each field out of range by one is unrecognised, and in range by one is recognised`() {

            fun payload(segment: Long, ledger: Long, entry: Long, batchIndex: Int) = java.nio.ByteBuffer.allocate(28).putLong(segment).putLong(ledger).putLong(entry).putInt(batchIndex).array().toHexString()
            val outOfRange = listOf(payload(-1, 0, 0, -1), payload(0, -1, 0, -1), payload(0, 0, -1, -1), payload(0, 0, 0, -2))
            val inRange = listOf(payload(0, 0, 0, -1), payload(0, 0, 0, 0))

            outOfRange.forEach { assertThat(SegmentPositionCodec.read("${envelope}segment-position.1:$it")).isInstanceOf<MessageIdReading.Unrecognised>() }
            inRange.forEach { assertThat(SegmentPositionCodec.read("${envelope}segment-position.1:$it")).isInstanceOf<MessageIdReading.Recognised>() }
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Refused {

        @Test
        fun `a broken envelope is refused, naming what's broken`() {

            val valuesAndReasons = mapOf(
                "topic://tenant/namespace/orders-:ID:segment-position.1:00" to "doesn't start with -:TOPIC:",
                "x-:TOPIC:topic://tenant/namespace/orders-:ID:segment-position.1:00" to "doesn't start with -:TOPIC:",
                "-:TOPIC:topic://tenant/namespace/orders-:ID:-:TOPIC:x" to "-:TOPIC: more than once",
                "-:TOPIC:topic://tenant/namespace/orders" to "no -:ID:",
                "-:TOPIC:topic://tenant/namespace/orders-:ID:segment-position.1:00-:ID:00" to "-:ID: more than once",
                "-:TOPIC:not a topic-:ID:segment-position.1:00" to "topic doesn't parse",
                "-:TOPIC:-:ID:segment-position.1:00" to "topic doesn't parse",
            )

            valuesAndReasons.forEach { (value, reason) -> assertThat(SegmentPositionCodec.read(value)).isInstanceOf<MessageIdReading.Refused>().prop(MessageIdReading.Refused::reason).contains(reason) }
        }

        @Test
        fun `the refused value is made safe before it's named`() {

            val reading = SegmentPositionCodec.read("no envelope\u0000\n" + "x".repeat(1_000))

            assertThat(reading).isInstanceOf<MessageIdReading.Refused>().prop(MessageIdReading.Refused::reason).contains("no envelope\\u0000\\u000a")
            assertThat(reading).isInstanceOf<MessageIdReading.Refused>().prop(MessageIdReading.Refused::reason).contains("(1013 characters)")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Fuzzing {

        private val random = Random(seed = 20261229)

        @Test
        fun `any input reads as recognised and re-encodes to itself, as unrecognised and round-trips, or as refused, and never throws`() {

            val seeds = List(500) { validId().let(SegmentPositionCodec::write) } + List(500) { randomPayloadInValidEnvelope() } + listOf(pinned)
            val inputs = seeds + seeds.flatMap { seed -> List(10) { mutate(seed) } }

            inputs.forEach { input ->
                when (val reading = SegmentPositionCodec.read(input)) {
                    is MessageIdReading.Recognised -> assertThat(SegmentPositionCodec.write(reading.id)).isEqualTo(input)
                    is MessageIdReading.Unrecognised -> assertThat(SegmentPositionCodec.write(reading.id)).isEqualTo(input)
                    is MessageIdReading.Refused -> Unit
                }
            }
        }

        private fun validId() = PulsarMessageId(topic = topic, segment = random.nextLong(0, Long.MAX_VALUE), ledger = random.nextLong(0, Long.MAX_VALUE), entry = random.nextLong(0, Long.MAX_VALUE), batchIndex = random.nextInt(-1, Int.MAX_VALUE))

        private fun randomPayloadInValidEnvelope() = "-:TOPIC:${topic.fullName.value}-:ID:segment-position.1:${random.nextBytes(28).toHexString()}"

        private fun mutate(value: String): String {

            val position = random.nextInt(value.length)
            val character = alphabet[random.nextInt(alphabet.length)]
            return when (random.nextInt(3)) {
                0 -> value.substring(0, position) + character + value.substring(position + 1)
                1 -> value.substring(0, position) + character + value.substring(position)
                else -> value.removeRange(position, position + 1)
            }
        }

        private val alphabet = "0123456789abcdefABCDEF-:/.IDTOPICsegmentposition\u0000\u202e"
    }
}
