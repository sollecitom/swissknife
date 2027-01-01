package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import com.google.common.util.concurrent.ExecutionError
import com.google.common.util.concurrent.UncheckedExecutionException
import org.apache.avro.AvroMissingFieldException
import org.apache.avro.AvroRuntimeException
import org.apache.avro.AvroTypeException
import org.apache.avro.InvalidNumberEncodingException
import org.apache.avro.SchemaParseException
import org.apache.avro.SystemLimitException
import org.apache.avro.UnresolvedUnionException
import org.apache.pulsar.client.api.PulsarClientException
import org.apache.pulsar.client.api.SchemaSerializationException
import org.junit.jupiter.api.Test
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.io.EOFException
import java.nio.channels.ClosedChannelException
import javax.net.ssl.SSLHandshakeException

@TestInstance(PER_CLASS)
class PulsarDecodeFailureTests {

    @Test
    fun `every row the classifier holds has a case of its own`() {

        assertThat(casesByRow.keys).containsAtLeast(*PulsarDecodeFailure.classifiedRows.toTypedArray())
    }

    @Test
    fun `each row's case is classified as that row, as a skip or a retry`() {

        casesByRow.forEach { (row, cases) ->
            cases.forEach { failure ->
                when (val classification = PulsarDecodeFailure.classify(failure)) {
                    is PulsarDecoding.Undecodable -> assertThat(classification.row).isEqualTo(row)
                    is PulsarDecoding.Retry -> assertThat(classification.row).isEqualTo(row)
                    else -> throw AssertionError("Row ${row.label}'s case ${failure.javaClass.name} was $classification")
                }
            }
        }
    }

    @Test
    fun `corrupt bytes are skipped, and failures more resources or a fix could decode are retried`() {

        val skipped = setOf(DecodeRow.TRUNCATED, DecodeRow.BAD_VARINT, DecodeRow.INDEX_OUT_OF_RANGE, DecodeRow.MALFORMED_DATA, DecodeRow.BEYOND_ANY_JVM)

        casesByRow.forEach { (row, cases) ->
            cases.forEach { failure ->
                if (row in skipped) assertThat(PulsarDecodeFailure.classify(failure)).isInstanceOf<PulsarDecoding.Undecodable>() else assertThat(PulsarDecodeFailure.classify(failure)).isInstanceOf<PulsarDecoding.Retry>()
            }
        }
    }

    @Test
    fun `a transport end of stream, outside Avro, is unmatched, never skipped`() {

        val failure = wrapped(EOFException().thrownAt("java.net.SocketInputStream"))

        assertThat(PulsarDecodeFailure.classify(failure)).isInstanceOf<PulsarDecoding.Unmatched>().prop(PulsarDecoding.Unmatched::failure).isSameInstanceAs(failure)
    }

    @Test
    fun `a wrapped index failure, which no Avro site throws, is unmatched`() {

        assertThat(PulsarDecodeFailure.classify(wrapped(IndexOutOfBoundsException().thrownAt("org.apache.avro.io.BinaryDecoder")))).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `a corrupt-bytes failure with a Pulsar client exception in its chain is never skipped, but retried as a schema fetch`() {

        val failure = wrapped(EOFException().thrownAt("org.apache.avro.io.BinaryDecoder").apply { initCause(PulsarClientException.TimeoutException("slow")) })

        assertThat(PulsarDecodeFailure.classify(failure)).isInstanceOf<PulsarDecoding.Retry>().prop(PulsarDecoding.Retry::row).isEqualTo(DecodeRow.SCHEMA_FETCH)
    }

    @Test
    fun `a failure without stack frames is never skipped`() {

        val failure = wrapped(EOFException().apply { stackTrace = emptyArray() })

        assertThat(PulsarDecodeFailure.classify(failure)).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `an unsupported operation outside Avro's limit checks is unmatched`() {

        assertThat(PulsarDecodeFailure.classify(UnsupportedOperationException().thrownAt("org.apache.avro.io.FastReaderBuilder"))).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `an Avro failure subclass the table doesn't name is unmatched`() {

        assertThat(PulsarDecodeFailure.classify(wrapped(org.apache.avro.InvalidAvroMagicException("magic").thrownAt("org.apache.avro.file.DataFileStream")))).isInstanceOf<PulsarDecoding.Unmatched>()
    }

    @Test
    fun `a cycle in the cause chain ends the walk`() {

        val first = IllegalStateException("first")
        val second = IllegalStateException("second", first)
        first.initCause(second)

        assertThat(PulsarDecodeFailure.classify(first)).isInstanceOf<PulsarDecoding.Retry>().prop(PulsarDecoding.Retry::row).isEqualTo(DecodeRow.FAST_READER)
    }

    @Test
    fun `a collection over this heap's limit, as Avro itself refuses it, is retried as row 7`() {

        val schema = org.apache.avro.Schema.Parser().parse("""{"type":"array","items":"null"}""")
        val bytes = java.io.ByteArrayOutputStream().also { out -> org.apache.avro.io.EncoderFactory.get().binaryEncoder(out, null).apply { writeLong(Int.MAX_VALUE - 9L); flush() } }.toByteArray()

        val thrown = catchingFailures { org.apache.avro.generic.GenericDatumReader<Any>(schema).read(null, org.apache.avro.io.DecoderFactory.get().binaryDecoder(bytes, null)) }.exceptionOrNull()!!

        assertThat(PulsarDecodeFailure.classify(wrapped(thrown))).isInstanceOf<PulsarDecoding.Retry>().prop(PulsarDecoding.Retry::row).isEqualTo(DecodeRow.COLLECTION_LIMIT)
    }

    @Test
    fun `schema and code failures, as Avro itself throws them, are retried as row 8`() {

        val record = org.apache.avro.Schema.Parser().parse("""{"type":"record","name":"Thing","fields":[{"name":"name","type":"string"}]}""")
        val union = org.apache.avro.Schema.Parser().parse("""["null","string"]""")
        val thrown = listOf(
            catchingFailures { org.apache.avro.Schema.Parser().parse("{") },
            catchingFailures { org.apache.avro.generic.GenericRecordBuilder(record).build() },
            catchingFailures { org.apache.avro.generic.GenericData.get().resolveUnion(union, 42) },
        ).map { it.exceptionOrNull()!! } + tracingTypeFailureInTheFastReader()

        thrown.forEach { failure -> assertThat(PulsarDecodeFailure.classify(wrapped(failure))).isInstanceOf<PulsarDecoding.Retry>().prop(PulsarDecoding.Retry::row).isEqualTo(DecodeRow.SCHEMA_OR_CODE) }
    }

    private val casesByRow: Map<DecodeRow, List<Throwable>> = mapOf(
        DecodeRow.TRUNCATED to listOf(wrapped(EOFException().thrownAt("org.apache.avro.io.BinaryDecoder"))),
        DecodeRow.BAD_VARINT to listOf(wrapped(InvalidNumberEncodingException("varint").thrownAt("org.apache.avro.io.BinaryDecoder"))),
        DecodeRow.INDEX_OUT_OF_RANGE to listOf(wrapped(AvroTypeException("union index").thrownAt("org.apache.avro.io.FastReaderBuilder"))),
        DecodeRow.MALFORMED_DATA to listOf(wrapped(AvroRuntimeException("Malformed data").thrownAt("org.apache.avro.io.BinaryDecoder"))),
        DecodeRow.COLLECTION_LIMIT to listOf(wrapped(SystemLimitException("too many items"))),
        DecodeRow.SCHEMA_OR_CODE to listOf(wrapped(SchemaParseException("bad schema")), wrapped(AvroMissingFieldException("missing", org.apache.avro.Schema.Field("colour", org.apache.avro.Schema.create(org.apache.avro.Schema.Type.STRING)))), wrapped(UnresolvedUnionException(org.apache.avro.Schema.create(org.apache.avro.Schema.Type.NULL), "datum"))),
        DecodeRow.BEYOND_ANY_JVM to listOf(UnsupportedOperationException("too large").thrownAt("org.apache.avro.SystemLimitException")),
        DecodeRow.FAST_READER to listOf(IllegalStateException("fast reader").thrownAt("org.apache.avro.io.FastReaderBuilder")),
        DecodeRow.SCHEMA_FETCH to listOf(SchemaSerializationException(PulsarClientException.TimeoutException("fetch timed out")), SchemaSerializationException(IllegalStateException("wrapped", PulsarClientException.ConnectException("refused")))),
        DecodeRow.SCHEMA_FETCH_CONNECTION to listOf(wrapped(ClosedChannelException()), wrapped(SSLHandshakeException("handshake"))),
        DecodeRow.UNCLEAR_SERIALIZATION to listOf(SchemaSerializationException("no cause")),
        DecodeRow.UNPARSEABLE_WRITER_SCHEMA to listOf(SchemaParseException("unparseable")),
        DecodeRow.READER_CACHE to listOf(UncheckedExecutionException(IllegalStateException("loading failed")), ExecutionError(LinkageErrorStandIn())),
    )

    private fun wrapped(cause: Throwable) = SchemaSerializationException(cause)

    // A subclass of row 5's AvroTypeException, thrown where row 5's frame check would pass, so the case fails if row 5 ever matches subclasses, not the exact class.
    private fun tracingTypeFailureInTheFastReader() = org.apache.avro.path.TracingAvroTypeException(AvroTypeException("not an enum")).thrownAt("org.apache.avro.io.FastReaderBuilder")

    private fun <FAILURE : Throwable> FAILURE.thrownAt(className: String): FAILURE = apply { stackTrace = arrayOf(StackTraceElement(className, "read", "Source.java", 1)) }

    /* ExecutionError wraps an Error; a plain one stands in, since the classifier looks only at the wrapper. */
    private class LinkageErrorStandIn : Error("stand-in")
}
