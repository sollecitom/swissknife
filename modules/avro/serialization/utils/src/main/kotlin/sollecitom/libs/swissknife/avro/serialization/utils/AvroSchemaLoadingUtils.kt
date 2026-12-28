package sollecitom.libs.swissknife.avro.serialization.utils

import sollecitom.libs.swissknife.resource.utils.ResourceLoader
import org.apache.avro.Schema

/** Loads and parses an Avro schema from a classpath resource, optionally resolving [referencedTypes] by name. */
fun avroSchemaAt(relativePath: String, referencedTypes: Map<String, Schema> = emptyMap()): Schema = ResourceLoader.readAsText(relativePath).let(Schema.Parser().addTypes(referencedTypes.values)::parse)