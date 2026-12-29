package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

/**
 * Classifies what Pulsar's `value()` threw while decoding an Avro message, as rows 3 to 17 of the decoding table, read against Avro 1.12.2 and Pulsar 5.0.2.
 *
 * Each row is data: the exception's class, matched by name and exactly; whether it arrives raw or as the direct cause of Pulsar's `SchemaSerializationException`; and, for the rows
 * that skip on corrupt bytes, that its top stack frame is in Avro. Every row but the schema-fetch one also requires that no Pulsar client exception appears anywhere in the chain,
 * because Pulsar's client exception is itself an `IOException`. Classes are matched by name because Pulsar's aren't on the compile classpath. Without stack frames (a JVM run with
 * `-XX:-StackTraceInThrowable`), the frame checks fail and those rows become unmatched: such a JVM retries more, and never skips wrongly.
 */
internal object PulsarDecodeFailure {

    /** The row [failure] matches, as a skip or a retry, or [PulsarDecoding.Unmatched] if none does. */
    fun classify(failure: Throwable): PulsarDecoding<Nothing> {

        val row = rows.firstOrNull { it.matches(failure) } ?: return PulsarDecoding.Unmatched(failure)
        return if (row.skips) PulsarDecoding.Undecodable(row.row) else PulsarDecoding.Retry(row.row, failure)
    }

    /** Every row the classifier holds, in the order it tries them. */
    val classifiedRows: Set<DecodeRow> get() = rows.mapTo(linkedSetOf(), Row::row)

    private val rows = listOf(
        Row(DecodeRow.TRUNCATED, classNames = setOf("java.io.EOFException"), arrives = Arrives.Wrapped, topFrameIn = AVRO_PACKAGE, skips = true),
        Row(DecodeRow.BAD_VARINT, classNames = setOf("org.apache.avro.InvalidNumberEncodingException"), arrives = Arrives.Wrapped, topFrameIn = AVRO_PACKAGE, skips = true),
        Row(DecodeRow.INDEX_OUT_OF_RANGE, classNames = setOf("org.apache.avro.AvroTypeException"), arrives = Arrives.Wrapped, topFrameIn = AVRO_PACKAGE, skips = true),
        Row(DecodeRow.MALFORMED_DATA, classNames = setOf("org.apache.avro.AvroRuntimeException"), arrives = Arrives.Wrapped, topFrameIn = AVRO_PACKAGE, skips = true),
        Row(DecodeRow.COLLECTION_LIMIT, classNames = setOf("org.apache.avro.SystemLimitException"), arrives = Arrives.Wrapped, skips = false),
        Row(
            DecodeRow.SCHEMA_OR_CODE,
            classNames = setOf(
                "org.apache.avro.SchemaParseException",
                "org.apache.avro.AvroMissingFieldException",
                "org.apache.avro.UnresolvedUnionException",
                "org.apache.avro.message.MissingSchemaException",
                "org.apache.avro.message.BadHeaderException",
                "org.apache.avro.SchemaBuilderException",
                "org.apache.avro.path.TracingAvroTypeException",
            ),
            arrives = Arrives.Wrapped,
            skips = false,
        ),
        Row(DecodeRow.BEYOND_ANY_JVM, classNames = setOf("java.lang.UnsupportedOperationException"), arrives = Arrives.Raw, topFrameClass = "org.apache.avro.SystemLimitException", skips = true),
        Row(DecodeRow.FAST_READER, classNames = setOf("java.lang.IllegalStateException"), arrives = Arrives.Raw, skips = false),
        Row(DecodeRow.SCHEMA_FETCH, classNames = emptySet(), arrives = Arrives.WrappingClientException, skips = false),
        Row(DecodeRow.SCHEMA_FETCH_CONNECTION, classNames = setOf("java.nio.channels.ClosedChannelException", "javax.net.ssl.SSLException"), arrives = Arrives.Wrapped, includingSubclasses = true, skips = false),
        Row(DecodeRow.UNCLEAR_SERIALIZATION, classNames = emptySet(), arrives = Arrives.WithoutCause, skips = false),
        Row(DecodeRow.UNPARSEABLE_WRITER_SCHEMA, classNames = setOf("org.apache.avro.SchemaParseException"), arrives = Arrives.Raw, skips = false),
        Row(DecodeRow.READER_CACHE, classNames = setOf("com.google.common.util.concurrent.UncheckedExecutionException", "com.google.common.util.concurrent.ExecutionError"), arrives = Arrives.Raw, skips = false),
    )

    private class Row(
        val row: DecodeRow,
        val classNames: Set<String>,
        val arrives: Arrives,
        val skips: Boolean,
        val topFrameIn: String? = null,
        val topFrameClass: String? = null,
        val includingSubclasses: Boolean = false,
    ) {

        fun matches(failure: Throwable): Boolean {

            if (arrives != Arrives.WrappingClientException && failure.hasClientExceptionInChain()) return false
            val matched = when (arrives) {
                Arrives.Raw -> failure
                Arrives.Wrapped -> failure.takeIf { it.isSchemaSerializationException() }?.cause ?: return false
                Arrives.WrappingClientException -> return failure.isSchemaSerializationException() && failure.cause?.hasClientExceptionInChain() == true
                Arrives.WithoutCause -> return failure.isSchemaSerializationException() && failure.cause == null
            }
            return matched.isOneOf(classNames) && matched.topFrameMatches()
        }

        private fun Throwable.isOneOf(names: Set<String>) = if (includingSubclasses) javaClass.selfAndSuperclassNames().any { it in names } else javaClass.name in names

        private fun Throwable.topFrameMatches(): Boolean {

            if (topFrameIn == null && topFrameClass == null) return true
            val top = stackTrace.firstOrNull() ?: return false
            return (topFrameIn == null || top.className.startsWith(topFrameIn)) && (topFrameClass == null || top.className == topFrameClass)
        }
    }

    private enum class Arrives {
        /** Thrown as it is, outside Pulsar's wrapping. */
        Raw,
        /** As the direct cause of Pulsar's `SchemaSerializationException`. */
        Wrapped,
        /** A `SchemaSerializationException` with a Pulsar client exception somewhere in its causes: the writer-schema fetch failed. */
        WrappingClientException,
        /** A `SchemaSerializationException` with no cause at all. */
        WithoutCause,
    }

    private const val AVRO_PACKAGE = "org.apache.avro."
    private const val SCHEMA_SERIALIZATION_EXCEPTION = "org.apache.pulsar.client.api.SchemaSerializationException"
    private const val MAX_CHAIN_LENGTH = 64
    private val clientExceptionClassNames = setOf(
        "org.apache.pulsar.client.api.PulsarClientException",
        "org.apache.pulsar.client.api.v5.PulsarClientException",
        "org.apache.pulsar.shade.org.apache.pulsar.client.api.PulsarClientException",
    )

    private fun Throwable.isSchemaSerializationException() = javaClass.name == SCHEMA_SERIALIZATION_EXCEPTION

    /* Whether this or any of its causes is a Pulsar client exception, of any subclass. The walk is bounded and stops at a cycle, since the chain comes from outside our code. */
    private fun Throwable.hasClientExceptionInChain(): Boolean {

        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = this
        while (current != null && seen.size < MAX_CHAIN_LENGTH && seen.add(current)) {
            if (current.javaClass.selfAndSuperclassNames().any { it in clientExceptionClassNames }) return true
            current = current.cause
        }
        return false
    }

    private fun Class<*>.selfAndSuperclassNames(): Sequence<String> = generateSequence(this) { it.superclass }.map(Class<*>::getName)
}
