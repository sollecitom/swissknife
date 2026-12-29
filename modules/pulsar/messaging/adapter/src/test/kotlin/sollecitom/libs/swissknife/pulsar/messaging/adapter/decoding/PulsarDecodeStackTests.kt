package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.pulsar.PulsarVersion
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.AvroDecodeStack.Companion.encoded
import org.apache.avro.Schema as AvroSchema

/* The decoding table was read against these versions and this configuration: a change to any of them fails here until the table is checked again. */
@TestInstance(PER_CLASS)
class PulsarDecodeStackTests {

    @Test
    fun `the table was read against Avro 1_12_2`() {

        assertThat(AvroSchema::class.java.`package`.implementationVersion).isEqualTo("1.12.2")
    }

    @Test
    fun `the table was read against Pulsar 5_0_2`() {

        assertThat(PulsarVersion.getVersion()).isEqualTo("5.0.2")
    }

    @Test
    fun `Avro's fast reader, which Pulsar's reader uses, is on`() {

        assertThat(GenericData.get().isFastReaderEnabled).isTrue()
    }

    @Test
    fun `Pulsar decodes with the writer's schema as its reader, so no resolution happens before ours`() {

        val writer = AvroSchema.Parser().parse("""{"type":"record","name":"Thing","fields":[{"name":"name","type":"string"}]}""")
        val newer = AvroSchema.Parser().parse("""{"type":"record","name":"Thing","fields":[{"name":"name","type":"string"},{"name":"colour","type":"string","default":"unknown"}]}""")
        val stack = AvroDecodeStack(readerSchema = newer, writerSchemasByVersion = mapOf(0L to writer, 1L to newer))

        val decoded = stack.decode(GenericRecordBuilder(writer).set("name", "first").build().encoded(), version = 0)

        // Pulsar marks the schema it parsed with its read-offset property, so the fields say which schema it read with.
        assertThat(decoded.schema.fields.map { it.name() }).isEqualTo(writer.fields.map { it.name() })
    }
}
