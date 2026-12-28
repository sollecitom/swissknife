package sollecitom.libs.swissknife.http4k.utils

import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Request
import org.http4k.core.Response
import org.json.JSONArray
import org.json.JSONObject

/** Sets a JSON object as the request body, automatically setting Content-Type and Content-Length headers. */
fun Request.body(json: JSONObject) = body(json.toString()).contentType(ContentType.APPLICATION_JSON).replaceHeader(HttpHeaders.ContentLength, json.toString().toByteArray().size.toString())
fun Request.body(json: JSONArray) = body(json.toString()).contentType(ContentType.APPLICATION_JSON).replaceHeader(HttpHeaders.ContentLength, json.toString().toByteArray().size.toString())

fun Response.body(json: JSONObject) = body(json.toString()).contentType(ContentType.APPLICATION_JSON).replaceHeader(HttpHeaders.ContentLength, json.toString().toByteArray().size.toString())
fun Response.body(json: JSONArray) = body(json.toString()).contentType(ContentType.APPLICATION_JSON).replaceHeader(HttpHeaders.ContentLength, json.toString().toByteArray().size.toString())

/** This body's bytes, exactly as they arrived, without decoding them as text. */
fun Body.bytes(): ByteArray = payload.duplicate().let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) }
