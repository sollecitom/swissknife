package sollecitom.libs.swissknife.http4k.utils

import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.json.utils.serde.JsonSerializer
import org.http4k.core.ContentType
import org.http4k.core.Response
import org.http4k.filter.ResponseFilters
import org.json.JSONArray
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.parse

/** This response's body as one JSON object, refusing anything [JSONObject.parse] refuses. */
fun Response.bodyJsonObject(): JSONObject = JSONObject.parse(body.bytes())

/** This response's body as one JSON array, refusing anything [JSONArray.parse] refuses. */
fun Response.bodyJsonArray(): JSONArray = JSONArray.parse(body.bytes())

fun <VALUE : Any> Response.body(deserializer: JsonDeserializer<VALUE>): VALUE = bodyJsonObject().let(deserializer::deserialize)

fun <VALUE : Any> Response.body(value: VALUE, serializer: JsonSerializer<VALUE>) = body(serializer.serialize(value))

fun Response.header(header: HttpHeader, value: String) = header(header.name, value)
fun Response.replaceHeader(header: HttpHeader, value: String) = replaceHeader(header.name, value)

fun Response.contentType(contentType: ContentType) = replaceHeader(HttpHeaders.ContentType, contentType.toHeaderValue())

fun Response.contentLength(length: Int) = contentLength(length.toLong())
fun Response.contentLength(length: Long) = replaceHeader(HttpHeaders.ContentLength, length.toString())

/** A response filter that automatically adds the Content-Length header based on the body length. */
val ResponseFilters.AddContentLength get() = Modify({ response -> response.body.length?.takeUnless { it == 0L }?.let { length -> response.replaceHeader(HttpHeaders.ContentLength, length.toString()) } ?: response })