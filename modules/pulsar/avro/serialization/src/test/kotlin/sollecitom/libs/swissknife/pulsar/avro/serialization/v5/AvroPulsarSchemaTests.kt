package sollecitom.libs.swissknife.pulsar.avro.serialization.v5

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.apache.pulsar.client.api.SchemaSerializationException
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.apache.avro.Schema
import org.apache.avro.generic.GenericRecord
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.config.SubscriptionInitialPosition
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.avro.serialization.utils.AvroSerde
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import java.time.Duration
import org.apache.pulsar.client.api.v5.schema.Schema as PulsarSchema

/* The schema specification: v1 written and v2 read with its default, v2 written and read, on a scalable topic through `autoConsume()` and the writer's schema resolved against ours. */
@TestInstance(PER_CLASS)
class AvroPulsarSchemaTests {

    private val pulsar = newPulsarContainer().apply { start() }
    private val admin = pulsar.admin()
    private val client = PulsarClient.builder().serviceUrl(pulsar.pulsarBrokerUrl).build()

    @Test
    fun `the schema declares the serde's schema, as Avro, with no properties`() {

        val info = ThingV1Serde.asPulsarSchema().schemaInfo()

        assertThat(info.name()).isEqualTo("test.Thing")
        assertThat(info.type()).isEqualTo(SchemaType.AVRO)
        assertThat(Schema.Parser().parse(info.schema().decodeToString())).isEqualTo(ThingV1Serde.schema)
        assertThat(info.properties()).isEmpty()
    }

    @Test
    fun `a value written with an older schema is read with the newer one's default`() {

        val topic = newScalableTopic()
        client.newProducer(ThingV1Serde.asPulsarSchema()).topic(topic).create().use { producer -> producer.newMessage().value(ThingV1(name = "first")).send() }

        val received = receiveResolved(topic, ThingV2Serde.valueResolution())

        assertThat(received).isEqualTo(ThingV2(name = "first", colour = "unknown"))
    }

    @Test
    fun `a value written with the current schema is read as it was written`() {

        val topic = newScalableTopic()
        client.newProducer(ThingV2Serde.asPulsarSchema()).topic(topic).create().use { producer -> producer.newMessage().value(ThingV2(name = "second", colour = "blue")).send() }

        val received = receiveResolved(topic, ThingV2Serde.valueResolution())

        assertThat(received).isEqualTo(ThingV2(name = "second", colour = "blue"))
    }

    @Test
    fun `the schema decodes what it encodes`() {

        val schema = ThingV2Serde.asPulsarSchema()

        assertThat(schema.decode(schema.encode(ThingV2(name = "third", colour = "red")))).isEqualTo(ThingV2(name = "third", colour = "red"))
    }

    @Test
    fun `a value the serde can't encode fails as Pulsar's serialization exception, which the producer reads as not encodable`() {

        val failing = object : AvroSerde<ThingV1> by ThingV1Serde {
            override fun serialize(value: ThingV1): GenericRecord = throw IllegalStateException("can't map this value")
        }

        val result = catchingFailures { failing.asPulsarSchema().encode(ThingV1(name = "unmappable")) }

        assertThat(result).isFailure().isInstanceOf<SchemaSerializationException>()
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun <VALUE : Any> receiveResolved(topic: String, resolution: AvroValueResolution<VALUE>): VALUE {

        val consumer = client.newStreamConsumer(PulsarSchema.autoConsume()).topic(topic).subscriptionName("reader").subscriptionInitialPosition(SubscriptionInitialPosition.EARLIEST).subscribe()
        return consumer.use {
            val message = it.receive(Duration.ofSeconds(30)) ?: error("No message arrived on $topic")
            val writerSchema = (message.value().nativeObject() as GenericRecord).schema
            resolution.read(message.data(), writerSchema)
        }
    }

    private fun newScalableTopic(): String = "topic://public/default/things-${System.nanoTime()}".also { admin.scalableTopics().createScalableTopic(it, 1) }

    private data class ThingV1(val name: String)

    private data class ThingV2(val name: String, val colour: String)

    private object ThingV1Serde : AvroSerde<ThingV1> {

        override val schema: Schema = Schema.Parser().parse("""{"type":"record","name":"Thing","namespace":"test","fields":[{"name":"name","type":"string"}]}""")

        override fun serialize(value: ThingV1): GenericRecord = GenericRecordBuilder(schema).set("name", value.name).build()

        override fun deserialize(value: GenericRecord) = ThingV1(name = value["name"].toString())
    }

    private object ThingV2Serde : AvroSerde<ThingV2> {

        override val schema: Schema = Schema.Parser().parse("""{"type":"record","name":"Thing","namespace":"test","fields":[{"name":"name","type":"string"},{"name":"colour","type":"string","default":"unknown"}]}""")

        override fun serialize(value: ThingV2): GenericRecord = GenericRecordBuilder(schema).set("name", value.name).set("colour", value.colour).build()

        override fun deserialize(value: GenericRecord) = ThingV2(name = value["name"].toString(), colour = value["colour"].toString())
    }
}
