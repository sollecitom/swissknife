package sollecitom.libs.swissknife.pulsar.avro.serialization.v5

import org.apache.avro.generic.GenericDatumReader
import org.apache.avro.generic.GenericDatumWriter
import org.apache.avro.generic.GenericRecord
import org.apache.avro.io.DecoderFactory
import org.apache.avro.io.EncoderFactory
import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.apache.pulsar.client.api.v5.schema.SchemaType
import sollecitom.libs.swissknife.avro.serialization.utils.AvroSerde
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.apache.avro.Schema as AvroSchema

/**
 * The Pulsar v5 [Schema] a producer writes this serde's values with: `SchemaInfo(fullName, AVRO, schema JSON)` with no properties, so no reader ever skips a read offset.
 * Consumers don't decode with it: they receive under `Schema.autoConsume()` and resolve the writer's schema with [valueResolution].
 */
fun <VALUE : Any> AvroSerde<VALUE>.asPulsarSchema(): Schema<VALUE> = AvroPulsarSchema(this)

/** Reads values written with any version of this serde's schema that resolves against it, as consumers do once Pulsar has decoded a message with its writer's schema. */
fun <VALUE : Any> AvroSerde<VALUE>.valueResolution(): AvroValueResolution<VALUE> = AvroValueResolution(this)

/**
 * Reads a value's bytes, written with [read]'s writer schema, resolved against the serde's own schema, then maps the record with the serde. A reader per writer schema is kept,
 * and there are as many as the topic's schema versions.
 */
class AvroValueResolution<VALUE : Any> internal constructor(private val serde: AvroSerde<VALUE>) {

    private val readersByWriterSchema = ConcurrentHashMap<AvroSchema, GenericDatumReader<GenericRecord>>()

    /** The value in [bytes], read from their first byte with [writerSchema] resolved against the serde's schema. Throws when they don't resolve, or when the serde can't map the record. */
    fun read(bytes: ByteArray, writerSchema: AvroSchema): VALUE {

        val reader = readersByWriterSchema.computeIfAbsent(writerSchema) { writer -> GenericDatumReader(writer, serde.schema) }
        return serde.deserialize(reader.read(null, DecoderFactory.get().binaryDecoder(bytes, null)))
    }
}

private class AvroPulsarSchema<VALUE : Any>(private val serde: AvroSerde<VALUE>) : Schema<VALUE> {

    private val schemaInfo = SchemaInfo.of(serde.schema.fullName, SchemaType.AVRO, serde.schema.toString().encodeToByteArray(), emptyMap())
    private val writer = GenericDatumWriter<GenericRecord>(serde.schema)
    private val reader = GenericDatumReader<GenericRecord>(serde.schema)

    // An encoding failure is thrown as ValueEncodingFailed, which the producer adapter reads as a value it can't encode, so the message is refused as never published.
    override fun encode(message: VALUE): ByteArray = catchingFailures {
        val bytes = ByteArrayOutputStream()
        val encoder = EncoderFactory.get().binaryEncoder(bytes, null)
        writer.write(serde.serialize(message), encoder)
        encoder.flush()
        bytes.toByteArray()
    }.getOrElse { throw ValueEncodingFailed(it) }

    override fun decode(bytes: ByteArray): VALUE = serde.deserialize(reader.read(null, DecoderFactory.get().binaryDecoder(bytes, null)))

    override fun schemaInfo(): SchemaInfo = schemaInfo
}
