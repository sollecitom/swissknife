package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.MessageId
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import tools.jackson.core.ObjectReadContext
import tools.jackson.core.StreamReadConstraints
import tools.jackson.core.json.JsonFactory
import tools.jackson.core.json.JsonReadFeature
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.Optional
import kotlin.random.Random

/*
 * Random and mutated bytes through the JSON path: every outcome is decoded or one of rows J1 to J5, nothing throws, and each skip is checked independently: every J1 must fail a strict
 * JDK UTF-8 decoder, and every J2 must be refused by a second strict parser with its limits raised and repeated names allowed, so a skip never rests on our parser alone.
 */
@TestInstance(PER_CLASS)
class JsonDecodeFuzzingTests {

    private val seed = System.getProperty(FUZZ_SEED_PROPERTY)?.toLong() ?: Random.nextLong()
    private val random = Random(seed)
    private val jsonRows = setOf(DecodeRow.NOT_UTF8, DecodeRow.NOT_JSON, DecodeRow.JSON_LIMIT, DecodeRow.JSON_POLICY, DecodeRow.NOT_AN_OBJECT, DecodeRow.NULL_VALUE)
    private val byteOrderMark = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
    private val seeds = listOf(
        """{"id":"a1","amount":12.5,"tags":["x","y"],"nested":{"ok":true,"none":null}}""",
        """{"name":"\u00e9t\u00e9 \ud83d\ude00","n":-1e3}""",
        "{}",
        nested(511), nested(512), nested(513),
        """{"a":1,"a":2}""",
        """{"s":"\uD800"}""", """{"s":"a\uD800b"}""",
        """{"n":${"1".repeat(1_000)}}""", """{"n":${"1".repeat(1_001)}}""",
        """{"n":1e1000}""", """{"n":1e1001}""",
    ).map(String::encodeToByteArray) + listOf(
        byteOrderMark + """{"a":1}""".encodeToByteArray(),
        byteOrderMark + byteOrderMark + """{"a":1}""".encodeToByteArray(),
        """{"a":"""".encodeToByteArray() + byteArrayOf(0xc0.toByte(), 0xaf.toByte()) + """"}""".encodeToByteArray(),
    )
    private val alphabet = "{}[]\":,0123456789.eE+-truefalsnul \\u\n\t".encodeToByteArray() + byteArrayOf(0xc3.toByte(), 0xa9.toByte(), 0xff.toByte(), 0xed.toByte(), 0xa0.toByte(), 0x80.toByte(), 0xef.toByte(), 0xbb.toByte(), 0xbf.toByte(), 0xc0.toByte())
    private val laxerStrictParser: JsonFactory = JsonReadFeature.entries.fold(JsonFactory.builder()) { builder, allowance -> builder.disable(allowance) }
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(100_000).maxNumberLength(1_000_000).maxStringLength(Int.MAX_VALUE).build())
        .build()

    @Test
    fun `any bytes decode, or are one of the JSON rows, never throw, and every skip holds independently`() {

        val inputs = seeds + List(2_000) { random.nextBytes(random.nextInt(0, 64)) } + seeds.flatMap { bytes -> List(200) { mutate(bytes) } }

        inputs.forEach { input ->
            val outcome = catchingFailures { PulsarMessageDecoding.json(BytesMessage(input)) }.getOrElse { throw failure("Decoding JSON threw", it) }
            val row = when (outcome) {
                is PulsarDecoding.Decoded -> null
                is PulsarDecoding.Undecodable -> outcome.row
                is PulsarDecoding.Retry -> outcome.row
                is PulsarDecoding.Unmatched -> throw failure("Unmatched JSON outcome", outcome.failure)
            }
            if (row != null && row !in jsonRows) throw failure("JSON outcome $row isn't a JSON row", null)
            if (row == DecodeRow.NOT_UTF8 && input.isUtf8()) throw failure("Skipped as not UTF-8, but a strict UTF-8 decoder reads it", null)
            if (row == DecodeRow.NOT_JSON && laxerStrictParser.accepts(input)) throw failure("Skipped as not JSON, but a second strict parser reads it", null)
        }
    }

    private fun failure(what: String, cause: Throwable?) = AssertionError("$what, with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed", cause)

    private fun ByteArray.isUtf8(): Boolean = catchingFailures { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(this)) }.isSuccess

    /*
     * Reads exactly one JSON value and nothing after it, as RFC 8259 defines JSON text, from the bytes as UTF-8 (a J2 is always valid UTF-8) after one leading byte order mark, which
     * RFC 8259 lets a parser ignore. It parses text, not bytes, so it never guesses another encoding, as a byte parser does for input that looks like UTF-16.
     */
    private fun JsonFactory.accepts(bytes: ByteArray): Boolean = catchingFailures {
        createParser(ObjectReadContext.empty(), bytes.decodeToString().removePrefix("\uFEFF")).use { parser ->
            var depth = 0
            do {
                val token = parser.nextToken() ?: return@catchingFailures false
                if (token.isStructStart) depth++ else if (token.isStructEnd) depth--
            } while (depth > 0)
            parser.nextToken() == null
        }
    }.getOrDefault(false)

    private fun mutate(bytes: ByteArray): ByteArray {

        if (bytes.isEmpty()) return byteArrayOf(alphabet[random.nextInt(alphabet.size)])
        val position = random.nextInt(bytes.size)
        val byte = alphabet[random.nextInt(alphabet.size)]
        return when (random.nextInt(3)) {
            0 -> bytes.copyOf().also { it[position] = byte }
            1 -> bytes.copyOfRange(0, position) + byte + bytes.copyOfRange(position, bytes.size)
            else -> bytes.copyOfRange(0, position) + bytes.copyOfRange(position + 1, bytes.size)
        }
    }

    private fun nested(depth: Int) = "{\"a\":".repeat(depth) + "1" + "}".repeat(depth)

    private class BytesMessage(private val bytes: ByteArray) : Message<String> {
        override fun value(): String = bytes.decodeToString()
        override fun data() = bytes
        override fun id(): MessageId = throw UnsupportedOperationException()
        override fun key(): Optional<String> = Optional.empty()
        override fun properties(): Map<String, String> = emptyMap()
        override fun publishTime(): Instant = Instant.EPOCH
        override fun eventTime(): Optional<Instant> = Optional.empty()
        override fun sequenceId() = 0L
        override fun producerName(): Optional<String> = Optional.empty()
        override fun topic() = "topic://public/default/json"
        override fun redeliveryCount() = 0
        override fun size() = bytes.size
        override fun replicatedFrom(): Optional<String> = Optional.empty()
    }

    private companion object {
        const val FUZZ_SEED_PROPERTY = "decoding.fuzz.seed"
    }
}
