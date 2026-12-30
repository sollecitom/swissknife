package sollecitom.libs.swissknife.http4k.utils.lens

import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.lens.BiDiBodyLensSpec
import org.http4k.lens.BodyLensSpec
import org.http4k.lens.ContentNegotiation
import org.http4k.lens.Meta
import org.http4k.lens.ParamMeta
import org.http4k.lens.ParamMeta.ArrayParam
import org.http4k.lens.ParamMeta.ObjectParam
import org.http4k.lens.httpBodyRoot
import org.json.JSONArray
import org.json.JSONObject
import sollecitom.libs.swissknife.http4k.utils.bytes
import sollecitom.libs.swissknife.json.parsing.parse

/** Creates a body lens spec for a JSON object with `application/json` content type, reading the body's bytes and refusing anything [JSONObject.parse] refuses. */
fun Body.Companion.jsonObject(description: String? = null, contentNegotiation: ContentNegotiation = ContentNegotiation.StrictNoDirective): BiDiBodyLensSpec<JSONObject> = jsonBody(ObjectParam, description, contentNegotiation).map({ body -> JSONObject.parse(body.bytes()) }, { json -> Body(json.toString()) })

/** Creates a body lens spec for a JSON array with `application/json` content type, reading the body's bytes and refusing anything [JSONArray.parse] refuses. */
fun Body.Companion.jsonArray(description: String? = null, contentNegotiation: ContentNegotiation = ContentNegotiation.StrictNoDirective): BiDiBodyLensSpec<JSONArray> = jsonBody(ArrayParam(ObjectParam), description, contentNegotiation).map({ body -> JSONArray.parse(body.bytes()) }, { json -> Body(json.toString()) })

/** Maps a JSON object body lens to a domain type using a [JsonSerde], validating a body against its schema, if it has one, up to [maxNestingDepth] (what raising it costs is in [JsonSchema.validate]). */
fun <VALUE : Any> BiDiBodyLensSpec<JSONObject>.map(serde: JsonSerde<VALUE>, maxNestingDepth: Int = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH): BiDiBodyLensSpec<VALUE> = map({ json -> json.validatedAgainstSchemaOf(serde, maxNestingDepth).let(serde::deserialize) }, serde::serialize)

/** Maps a JSON object body lens to a domain type using a [JsonDeserializer] (read-only), validating a body against its schema, if it has one, up to [maxNestingDepth] (what raising it costs is in [JsonSchema.validate]). */
fun <VALUE : Any> BodyLensSpec<JSONObject>.map(deserializer: JsonDeserializer<VALUE>, maxNestingDepth: Int = JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH): BodyLensSpec<VALUE> = map { json -> json.validatedAgainstSchemaOf(deserializer, maxNestingDepth).let(deserializer::deserialize) }

private fun JSONObject.validatedAgainstSchemaOf(deserializer: JsonDeserializer<*>, maxNestingDepth: Int): JSONObject = apply {
    (deserializer as? JsonSerde.SchemaAware<*>)?.schema?.validate(this, maxNestingDepth = maxNestingDepth)?.let { failure -> throw IllegalArgumentException("The body doesn't match its schema: ${failure.message}") }
}

private fun jsonBody(paramMeta: ParamMeta, description: String?, contentNegotiation: ContentNegotiation) = httpBodyRoot(listOf(Meta(true, "body", paramMeta, "body", description, emptyMap())), ContentType.APPLICATION_JSON, contentNegotiation)
