package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.MessageId
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.time.Instant
import java.util.Optional
import kotlin.random.Random

/* Random and mutated bytes through the JSON path: every outcome is decoded or one of rows J1 to J5, and nothing throws. */
@TestInstance(PER_CLASS)
class JsonDecodeFuzzingTests {

    private val seed = System.getProperty(FUZZ_SEED_PROPERTY)?.toLong() ?: Random.nextLong()
    private val random = Random(seed)
    private val jsonRows = setOf(DecodeRow.NOT_UTF8, DecodeRow.NOT_JSON, DecodeRow.JSON_LIMIT, DecodeRow.JSON_POLICY, DecodeRow.NOT_AN_OBJECT, DecodeRow.NULL_VALUE)
    private val valid = listOf("""{"id":"a1","amount":12.5,"tags":["x","y"],"nested":{"ok":true,"none":null}}""", """{"name":"\u00e9t\u00e9 \ud83d\ude00","n":-1e3}""", "{}").map(String::encodeToByteArray)
    private val alphabet = "{}[]\":,0123456789.eE+-truefalsnul \\u\n\t".encodeToByteArray() + byteArrayOf(0xc3.toByte(), 0xa9.toByte(), 0xff.toByte(), 0xed.toByte(), 0xa0.toByte(), 0x80.toByte())

    @Test
    fun `any bytes decode, or are one of the JSON rows, and never throw`() {

        val inputs = valid + List(2_000) { random.nextBytes(random.nextInt(0, 64)) } + valid.flatMap { bytes -> List(500) { mutate(bytes) } }

        inputs.forEach { input ->
            val outcome = try {
                PulsarMessageDecoding.json(BytesMessage(input))
            } catch (failure: Exception) {
                throw AssertionError("Decoding JSON threw with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed", failure)
            }
            val row = when (outcome) {
                is PulsarDecoding.Decoded -> null
                is PulsarDecoding.Undecodable -> outcome.row
                is PulsarDecoding.Retry -> outcome.row
                is PulsarDecoding.Unmatched -> throw AssertionError("Unmatched JSON outcome with seed $seed", outcome.failure)
            }
            if (row != null && row !in jsonRows) throw AssertionError("JSON outcome $row isn't a JSON row, with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed")
        }
    }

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
