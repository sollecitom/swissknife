package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import java.net.URI
import java.util.zip.ZipFile
import org.apache.avro.Schema as AvroSchema

/* The services' real Avro schemas, from acme-schema-catalogue's jars on the test classpath, parsed together since they refer to each other's types by name. */
internal object CatalogueSchemas {

    private const val SCHEMAS_DIRECTORY = "avro/schemas/"

    /** Every record schema the catalogue's jars hold. Fails if any file doesn't parse once every other has. */
    fun records(): List<AvroSchema> {

        val known = linkedMapOf<String, AvroSchema>()
        var pending = schemaTexts()
        check(pending.isNotEmpty()) { "No catalogue schemas on the test classpath" }
        while (pending.isNotEmpty()) {
            val unparsed = pending.filter { text -> catchingFailures { Parsed(text, known.values) }.onSuccess { known.putAll(it.types) }.isFailure }
            check(unparsed.size < pending.size) { "${unparsed.size} catalogue schemas don't parse" }
            pending = unparsed
        }
        return known.values.filter { it.type == AvroSchema.Type.RECORD }
    }

    private class Parsed(text: String, knownTypes: Collection<AvroSchema>) {
        val types: Map<String, AvroSchema> = AvroSchema.Parser().addTypes(knownTypes).let { parser -> parser.parse(text).let { parser.types } }
    }

    private fun schemaTexts(): List<String> = CatalogueSchemas::class.java.classLoader.getResources(SCHEMAS_DIRECTORY.removeSuffix("/")).toList()
        .filter { it.protocol == "jar" }
        .map { url -> URI(url.path.substringBefore("!")).path }
        .distinct()
        .flatMap { jar -> ZipFile(jar).use { zip -> zip.entries().toList().filter { it.name.startsWith(SCHEMAS_DIRECTORY) && it.name.endsWith(".avsc") }.map { entry -> zip.getInputStream(entry).use { it.readBytes().decodeToString() } } } }
}
