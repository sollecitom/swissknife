package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import sollecitom.libs.swissknife.core.domain.text.OutsideText
import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import assertk.assertions.prop
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import java.nio.ByteBuffer
import kotlin.random.Random
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures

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
                PulsarMessageId(Topic.scalable(Name("orders")), segment = 1, ledger = 2, entry = 3, batchIndex = 0),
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

        @Test
        fun `the batch index decides before the topic`() {

            val earlierBatchLaterTopic = PulsarMessageId(Topic.parse("topic://tenant/namespace/payments"), segment = 2, ledger = 2, entry = 2, batchIndex = 0)
            val laterBatchEarlierTopic = PulsarMessageId(Topic.parse("topic://tenant/namespace/orders"), segment = 2, ledger = 2, entry = 2, batchIndex = 1)

            assertThat(earlierBatchLaterTopic.compareTo(laterBatchEarlierTopic)).isLessThan(0)
            assertThat(laterBatchEarlierTopic.compareTo(earlierBatchLaterTopic)).isGreaterThan(0)
        }

        @Test
        fun `topics whose parts differ never compare equal, even when their full names coincide`() {

            val tenantWithSlash = PulsarMessageId(Topic.scalable(Name("orders"), Topic.Namespace(Name("a/b"), Name("c"))), segment = 1, ledger = 1, entry = 1, batchIndex = 0)
            val namespaceWithSlash = PulsarMessageId(Topic.scalable(Name("orders"), Topic.Namespace(Name("a"), Name("b/c"))), segment = 1, ledger = 1, entry = 1, batchIndex = 0)

            assertThat(tenantWithSlash).isNotEqualTo(namespaceWithSlash)
            assertThat(tenantWithSlash.compareTo(namespaceWithSlash)).isNotEqualTo(0)
        }

        @Test
        fun `IDs are equal, with equal hash codes, when every field is`() {

            val same = PulsarMessageId(topic = Topic.parse("topic://tenant/namespace/orders"), segment = 3, ledger = 17, entry = 42, batchIndex = -1)

            assertThat(id).isEqualTo(same)
            assertThat(id.hashCode()).isEqualTo(same.hashCode())
            assertThat(id).isNotEqualTo(PulsarMessageId(topic = topic, segment = 3, ledger = 17, entry = 42, batchIndex = 0))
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
        fun `unrecognised IDs are equal, with equal hash codes, when their texts are`() {

            val one = (SegmentPositionCodec.read("${envelope}segment-position.2:$validPayload") as MessageIdReading.Unrecognised).id
            val same = (SegmentPositionCodec.read("${envelope}segment-position.2:$validPayload") as MessageIdReading.Unrecognised).id

            assertThat(one).isEqualTo(same)
            assertThat(one.hashCode()).isEqualTo(same.hashCode())
        }

        @Test
        fun `an unrecognised ID's string representation is made safe, while writing it keeps the text`() {

            val value = "${envelope}segment-position.2:\u0000\n${"x".repeat(1_000)}"

            val id = (SegmentPositionCodec.read(value) as MessageIdReading.Unrecognised).id

            assertThat(id.stringRepresentation.none { it.isISOControl() }).isTrue()
            assertThat(id.stringRepresentation).contains("(${value.length} characters)")
            assertThat(SegmentPositionCodec.write(id)).isEqualTo(value)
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

            fun payload(segment: Long, ledger: Long, entry: Long, batchIndex: Int) = ByteBuffer.allocate(28).putLong(segment).putLong(ledger).putLong(entry).putInt(batchIndex).array().toHexString()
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

        @Test
        fun `a topic that doesn't parse is refused without repeating the parser's words, so its raw text never reaches the reason`() {

            val value = "-:TOPIC:topic://tenant/namespace/\u0001${"x".repeat(300)}-:ID:segment-position.1:00"

            val reading = SegmentPositionCodec.read(value)

            assertThat(reading).isInstanceOf<MessageIdReading.Refused>().prop(MessageIdReading.Refused::reason).all {
                contains("topic doesn't parse")
                transform { reason -> reason.none(Char::isISOControl) }.isTrue()
                transform { reason -> reason.length }.isLessThanOrEqualTo(longestSafeReason(value))
            }
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Fuzzing {

        private val seed = System.getProperty(FUZZ_SEED_PROPERTY)?.toLong() ?: Random.nextLong()
        private val random = Random(seed)

        @Test
        fun `any input reads as recognised and re-encodes to itself, as unrecognised and round-trips, or as refused with a safe reason, and never throws`() = reportingSeedOnFailure {

            val seeds = List(500) { validId().let(SegmentPositionCodec::write) } + List(500) { randomPayloadInValidEnvelope() } + fixedSeeds
            val inputs = seeds + seeds.flatMap { seed -> List(10) { mutate(seed) } }

            inputs.forEach { input ->
                when (val reading = SegmentPositionCodec.read(input)) {
                    is MessageIdReading.Recognised -> assertThat(SegmentPositionCodec.write(reading.id)).isEqualTo(input)
                    is MessageIdReading.Unrecognised -> assertThat(SegmentPositionCodec.write(reading.id)).isEqualTo(input)
                    is MessageIdReading.Refused -> {
                        assertThat(reading.reason.none(Char::isISOControl)).isTrue()
                        assertThat(reading.reason.none { Character.getType(it) == Character.FORMAT.toInt() }).isTrue()
                        assertThat(reading.reason.none(Char::isSurrogate)).isTrue()
                        assertThat(reading.reason.length).isLessThanOrEqualTo(longestSafeReason(input))
                    }
                }
            }
        }

        @Test
        fun `a generated payload reads as recognised exactly when every field it encodes is in range`() = reportingSeedOnFailure {

            repeat(2_000) {
                val payload = random.nextBytes(28).also { bytes -> if (random.nextBoolean()) bytes.clearSignBits() }
                val fields = ByteBuffer.wrap(payload)
                val segment = fields.getLong()
                val ledger = fields.getLong()
                val entry = fields.getLong()
                val batchIndex = fields.getInt()
                val inRange = segment >= 0 && ledger >= 0 && entry >= 0 && batchIndex >= -1

                val reading = SegmentPositionCodec.read("-:TOPIC:${topic.fullName.value}-:ID:segment-position.1:${payload.toHexString()}")

                if (inRange) {
                    assertThat(reading).isInstanceOf<MessageIdReading.Recognised>().prop(MessageIdReading.Recognised::id).isEqualTo(PulsarMessageId(topic, segment = segment, ledger = ledger, entry = entry, batchIndex = batchIndex))
                } else {
                    assertThat(reading).isInstanceOf<MessageIdReading.Unrecognised>()
                }
            }
        }

        // A failed assertion or an exception is reported naming the seed; any other error passes on as itself.
        private fun reportingSeedOnFailure(test: () -> Unit) = catchingFailures(test).getOrElse { failure ->
            if (failure !is AssertionError && failure !is Exception) throw failure
            throw AssertionError("Fuzzing failed with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed", failure)
        }

        /* Clears the sign bit of each field, so about half the payloads land in range and the other half exercise every way of being out of it. */
        private fun ByteArray.clearSignBits() = listOf(0, 8, 16, 24).forEach { index -> this[index] = (this[index].toInt() and 0x7f).toByte() }

        private val fixedSeeds = listOf(
            pinned,
            "-:TOPIC:future://tenant/namespace/orders-:ID:segment-position.1:00000000000000030000000000000011000000000000002affffffff",
            "-:TOPIC:future://tenant/namespace/orders-:ID:segment-position.2:00",
            "-:TOPIC:topic://tenant/namespace/${"x".repeat(10_000)}-:ID:segment-position.1:00000000000000030000000000000011000000000000002affffffff",
            "-:TOPIC:topic://tenant/namespace/orders-:ID:segment-position.2:${"\uD83D\uDE00".repeat(200)}",
            "-:TOPIC:topic://tenant/namespace/orders\uD83D\uDE00-:ID:segment-position.1:00",
        )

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

        private val alphabet = "0123456789abcdefABCDEF-:/.IDTOPICsegmentposition\u0000\u202e\uD83D\uDE00"
    }

    /* The longest a refusal's reason may be: the fixed text before the value, the value cut to OutsideText's limit, and the note of the value's full length. */
    private fun longestSafeReason(value: String) = LONGEST_REFUSAL_PREFIX.length + OutsideText.MAX_LENGTH + "… (${value.length} characters)".length

    private companion object {
        const val FUZZ_SEED_PROPERTY = "codec.fuzz.seed"
        const val LONGEST_REFUSAL_PREFIX = "Message ID refused: it contains -:TOPIC: more than once: "
    }
}
