package sollecitom.libs.swissknife.avro.serialization.utils

import org.apache.avro.Schema
import org.apache.avro.generic.GenericRecord
import org.apache.avro.io.DecoderFactory
import org.apache.avro.io.EncoderFactory
import org.apache.avro.generic.GenericDatumReader
import org.apache.avro.generic.GenericDatumWriter
import sollecitom.libs.swissknife.kotlin.failure.policy.description
import java.io.ByteArrayOutputStream

/** Low-level utilities for converting between Avro [GenericRecord]s and binary byte arrays. */
object AvroSerializationUtils {

    /** Encodes a [GenericRecord] to Avro binary format. */
    fun writeAsBytes(record: GenericRecord, schema: Schema = record.schema): ByteArray {

        try {
            val writer = GenericDatumWriter<GenericRecord>(schema)
            val output = ByteArrayOutputStream()
            val encoder = EncoderFactory.get().binaryEncoder(output, null)
            writer.write(record, encoder)
            encoder.flush()
            output.close()
            return output.toByteArray()
        } catch (e: NullPointerException) {
            throw IllegalStateException(e.description(), e)
        }
    }

    /** Decodes Avro binary bytes into a [GenericRecord] using the given [schema]. */
    fun readFromBytes(bytes: ByteArray, readerSchema: Schema, writerSchema: Schema = readerSchema): GenericRecord {

        val reader = GenericDatumReader<GenericRecord>(writerSchema, readerSchema)
        val decoder = DecoderFactory.get().binaryDecoder(bytes, null)
        return reader.read(null, decoder)
    }
}