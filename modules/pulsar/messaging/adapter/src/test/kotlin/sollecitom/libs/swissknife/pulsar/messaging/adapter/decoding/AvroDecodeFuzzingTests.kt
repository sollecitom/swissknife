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
 * Random and mutated bytes through Pulsar's real Avro decode stack, for each test schema and each of the services' real schemas (acme-schema-catalogue), with Avro's fast reader on
 * and off: no outcome may be unmatched, the same inputs must be skipped in both modes, and every skip must hold on a thread with a larger stack, so a skip never depends on the environment. It's isolated, because turning the fast reader off changes the shared GenericData.
 * The schemas hold no collection of zero-byte items (`array<null>`): a random count of them below the heap's limit would decode for minutes, and row 7's own case covers the limit.
 */
@Isolated
@TestInstance(PER_CLASS)
class AvroDecodeFuzzingTests {

    private val seed = System.getProperty(FUZZ_SEED_PROPERTY)?.toLong() ?: Random.nextLong()
    private val random = Random(seed)
    private val schemas = (listOf("every-type.avsc", "event.avsc").map(::schemaResource) + CatalogueSchemas.records()).filterNot { it.holdsZeroByteCollection() }

    /* A collection whose items encode to no bytes decodes a random count of them for minutes, so such schemas are left out; row 7's own case covers the limit on them. */
    private fun org.apache.avro.Schema.holdsZeroByteCollection(seen: MutableSet<String> = mutableSetOf()): Boolean = when (type) {
        org.apache.avro.Schema.Type.ARRAY -> elementType.encodesToNoBytes() || elementType.holdsZeroByteCollection(seen)
        org.apache.avro.Schema.Type.MAP -> valueType.holdsZeroByteCollection(seen)
        org.apache.avro.Schema.Type.RECORD -> seen.add(fullName) && fields.any { it.schema().holdsZeroByteCollection(seen) }
        org.apache.avro.Schema.Type.UNION -> types.any { it.holdsZeroByteCollection(seen) }
        else -> false
    }

    private fun org.apache.avro.Schema.encodesToNoBytes(): Boolean = when (type) {
        org.apache.avro.Schema.Type.NULL -> true
        org.apache.avro.Schema.Type.FIXED -> fixedSize == 0
        org.apache.avro.Schema.Type.RECORD -> fields.all { it.schema().encodesToNoBytes() }
        else -> false
    }

    @Test
    fun `no decode outcome is unmatched, and every skip is a skip in both reader modes and on a larger stack`() = reportingSeedOnFailure {

        schemas.forEach { schema ->
            val stack = AvroDecodeStack(readerSchema = schema, writerSchemasByVersion = mapOf(0L to schema))
            val valid = RandomData(schema, VALID_RECORDS_PER_SCHEMA, random.nextLong()).map { (it as GenericRecord).encoded() }
            val inputs = valid + List(RANDOM_INPUTS_PER_SCHEMA) { random.nextBytes(random.nextInt(0, 64)) } + valid.flatMap { bytes -> List(MUTATIONS_PER_RECORD) { mutate(bytes) } }

            val skippedWithFastReader = stack.skippedAmong(inputs, mode = "the fast reader", schema = schema)
            val skippedWithoutFastReader = withFastReader(enabled = false) { stack.skippedAmong(inputs, mode = "the classic reader", schema = schema) }

            if (skippedWithFastReader != skippedWithoutFastReader) throw AssertionError("Skips differ between reader modes for ${schema.fullName}: ${(skippedWithFastReader - skippedWithoutFastReader).size} only with the fast reader, ${(skippedWithoutFastReader - skippedWithFastReader).size} only with the classic one")
            withFastReader(enabled = false) {
                skippedWithFastReader.forEach { index -> assertThat(onLargeStack { stack.classify(inputs[index]) }).isInstanceOf<PulsarDecoding.Undecodable>() }
            }
        }
    }

    /* The positions of the inputs this stack skips, failing on any unmatched outcome. */
    private fun AvroDecodeStack.skippedAmong(inputs: List<ByteArray>, mode: String, schema: org.apache.avro.Schema): Set<Int> = inputs.indices.filterTo(linkedSetOf()) { index ->
        when (val outcome = classify(inputs[index])) {
            is PulsarDecoding.Unmatched -> throw AssertionError("Unmatched decode failure with $mode for ${schema.fullName}", outcome.failure)
            is PulsarDecoding.Undecodable -> true
            else -> false
        }
    }

    private fun AvroDecodeStack.classify(bytes: ByteArray): PulsarDecoding<GenericRecord> = catchingFailures { decode(bytes, version = 0) }.fold(onSuccess = { PulsarDecoding.Decoded(it) }, onFailure = PulsarDecodeFailure::classify)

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

    // A failed assertion or an exception is reported naming the seed; any other error passes on as itself.
    private fun reportingSeedOnFailure(test: () -> Unit) = catchingFailures(test).getOrElse { failure ->
        if (failure !is AssertionError && failure !is Exception) throw failure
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
