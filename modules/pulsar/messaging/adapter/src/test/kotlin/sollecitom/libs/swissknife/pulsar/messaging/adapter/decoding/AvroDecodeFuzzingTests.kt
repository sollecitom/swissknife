package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import assertk.assertThat
import assertk.assertions.isInstanceOf
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecord
import org.apache.avro.util.RandomData
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.parallel.Isolated
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.AvroDecodeStack.Companion.encoded
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.AvroDecodeStack.Companion.schemaResource
import kotlin.random.Random

/*
 * Random and mutated bytes through Pulsar's real Avro decode stack, for each test schema, with Avro's fast reader on and off: no outcome may be unmatched, and every skip must hold with
 * the fast reader off and on a thread with a larger stack, so a skip never depends on the environment. It's isolated, because turning the fast reader off changes the shared GenericData.
 * The schemas hold no collection of zero-byte items (`array<null>`): a random count of them below the heap's limit would decode for minutes, and row 7's own case covers the limit.
 */
@Isolated
@TestInstance(PER_CLASS)
class AvroDecodeFuzzingTests {

    private val seed = System.getProperty(FUZZ_SEED_PROPERTY)?.toLong() ?: Random.nextLong()
    private val random = Random(seed)
    private val schemas = listOf("every-type.avsc", "event.avsc").map(::schemaResource)

    @Test
    fun `no decode outcome is unmatched, and every skip holds without the fast reader and with a larger stack`() = reportingSeedOnFailure {

        schemas.forEach { schema ->
            val stack = AvroDecodeStack(readerSchema = schema, writerSchemasByVersion = mapOf(0L to schema))
            val valid = RandomData(schema, VALID_RECORDS_PER_SCHEMA, random.nextLong()).map { (it as GenericRecord).encoded() }
            val inputs = valid + List(RANDOM_INPUTS_PER_SCHEMA) { random.nextBytes(random.nextInt(0, 64)) } + valid.flatMap { bytes -> List(MUTATIONS_PER_RECORD) { mutate(bytes) } }

            val skips = inputs.mapNotNull { input ->
                when (val outcome = stack.classify(input)) {
                    is PulsarDecoding.Unmatched -> throw AssertionError("Unmatched decode failure for ${schema.fullName}", outcome.failure)
                    is PulsarDecoding.Undecodable -> input
                    else -> null
                }
            }

            withFastReader(enabled = false) {
                inputs.forEach { input -> assertThat(stack.classify(input)).isNotUnmatched() }
                skips.forEach { skip -> assertThat(onLargeStack { stack.classify(skip) }).isInstanceOf<PulsarDecoding.Undecodable>() }
            }
        }
    }

    private fun AvroDecodeStack.classify(bytes: ByteArray): PulsarDecoding<GenericRecord> = catchingFailures { decode(bytes, version = 0) }.fold(onSuccess = { PulsarDecoding.Decoded(it) }, onFailure = PulsarDecodeFailure::classify)

    private fun assertk.Assert<PulsarDecoding<*>>.isNotUnmatched() = given { if (it is PulsarDecoding.Unmatched) throw AssertionError("Unmatched decode failure without the fast reader", it.failure) }

    private fun mutate(bytes: ByteArray): ByteArray {

        if (bytes.isEmpty()) return random.nextBytes(1)
        val position = random.nextInt(bytes.size)
        return when (random.nextInt(4)) {
            0 -> bytes.copyOf().also { it[position] = random.nextInt(256).toByte() }
            1 -> bytes.copyOfRange(0, position)
            2 -> bytes.copyOfRange(0, position) + random.nextBytes(random.nextInt(1, 8)) + bytes.copyOfRange(position, bytes.size)
            else -> bytes.copyOf().also { it[position] = (it[position].toInt() xor 0x80).toByte() }
        }
    }

    private fun <RESULT> withFastReader(enabled: Boolean, action: () -> RESULT): RESULT {

        val before = GenericData.get().isFastReaderEnabled
        GenericData.get().setFastReaderEnabled(enabled)
        return try {
            action()
        } finally {
            GenericData.get().setFastReaderEnabled(before)
        }
    }

    private fun <RESULT> onLargeStack(action: () -> RESULT): RESULT {

        var result: Result<RESULT>? = null
        val thread = Thread(null, { result = catchingFailures(action) }, "large-stack-decode", LARGE_STACK_BYTES)
        thread.start()
        thread.join()
        return result!!.getOrThrow()
    }

    private fun reportingSeedOnFailure(test: () -> Unit) = try {
        test()
    } catch (failure: AssertionError) {
        throw AssertionError("Fuzzing failed with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed", failure)
    } catch (failure: Exception) {
        throw AssertionError("Fuzzing failed with seed $seed; rerun it with -D$FUZZ_SEED_PROPERTY=$seed", failure)
    }

    private companion object {
        const val FUZZ_SEED_PROPERTY = "decoding.fuzz.seed"
        const val VALID_RECORDS_PER_SCHEMA = 50
        const val RANDOM_INPUTS_PER_SCHEMA = 500
        const val MUTATIONS_PER_RECORD = 20
        const val LARGE_STACK_BYTES = 64L * 1024 * 1024
    }
}
