package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import org.apache.avro.generic.GenericDatumWriter
import org.apache.avro.generic.GenericRecord
import org.apache.avro.io.EncoderFactory
import org.apache.pulsar.client.api.schema.SchemaInfoProvider
import org.apache.pulsar.client.impl.schema.generic.GenericSchemaImpl
import org.apache.pulsar.common.schema.SchemaInfo
import org.apache.pulsar.common.schema.SchemaType
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import org.apache.avro.Schema as AvroSchema

/* Pulsar's real Avro decode stack, as `autoConsume()` builds it: a generic schema that decodes with each message's writer schema, over a provider that knows the versions. */
internal class AvroDecodeStack(private val readerSchema: AvroSchema, writerSchemasByVersion: Map<Long, AvroSchema>) {

    private val infosByVersion = writerSchemasByVersion.mapValues { (_, schema) -> schema.asSchemaInfo() }
    private val schema = GenericSchemaImpl.of(readerSchema.asSchemaInfo(), false).apply { setSchemaInfoProvider(StubProvider(infosByVersion)) }

    /** What Pulsar decodes [bytes] to, as written with the writer schema of [version]. Throws whatever the stack throws. */
    fun decode(bytes: ByteArray, version: Long): GenericRecord = schema.decode(bytes, version.asSchemaVersion()).nativeObject as GenericRecord

    private class StubProvider(private val infosByVersion: Map<Long, SchemaInfo>) : SchemaInfoProvider {
        override fun getSchemaByVersion(schemaVersion: ByteArray): CompletableFuture<SchemaInfo> = CompletableFuture.completedFuture(infosByVersion[ByteBuffer.wrap(schemaVersion).long])
        override fun getLatestSchema(): CompletableFuture<SchemaInfo> = CompletableFuture.completedFuture(infosByVersion.maxBy { it.key }.value)
        override fun getTopicName() = "topic://public/default/decoding"
    }

    companion object {

        fun AvroSchema.asSchemaInfo(): SchemaInfo = SchemaInfo.builder().name(fullName).type(SchemaType.AVRO).schema(toString().toByteArray()).properties(emptyMap()).build()

        fun Long.asSchemaVersion(): ByteArray = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(this).array()

        fun GenericRecord.encoded(): ByteArray {

            val bytes = ByteArrayOutputStream()
            val encoder = EncoderFactory.get().binaryEncoder(bytes, null)
            GenericDatumWriter<GenericRecord>(schema).write(this, encoder)
            encoder.flush()
            return bytes.toByteArray()
        }

        fun schemaResource(name: String): AvroSchema = AvroSchema.Parser().parse(AvroDecodeStack::class.java.getResourceAsStream("/decoding/$name") ?: error("No test schema $name"))
    }
}
