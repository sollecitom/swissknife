package sollecitom.libs.swissknife.pulsar.json.serialization.v5

import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.json.parsing.attemptToParse
import sollecitom.libs.swissknife.json.utils.serde.JsonSerde
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.utils.ValueEncodingFailed

/**
 * The Pulsar v5 [Schema] a producer writes this serde's values with, as UTF-8 JSON under Pulsar's `STRING` schema.
 * Before sending, it parses its own bytes as strictly as consumers do, and refuses anything they wouldn't hand over, so no consumer of ours ever skips what we wrote. A refusal, and any
 * other encoding failure, is a [ValueEncodingFailed], which the producer adapter reads as a value it can't encode.
 */
fun <VALUE : Any> JsonSerde.SchemaAware<VALUE>.asPulsarSchema(): Schema<VALUE> = JsonPulsarSchema(this)

private class JsonPulsarSchema<VALUE : Any>(private val serde: JsonSerde.SchemaAware<VALUE>) : Schema<VALUE> {

    override fun encode(message: VALUE): ByteArray = encoding {

        val bytes = serde.serialize(message).toString().encodeToByteArray(throwOnInvalidSequence = true)
        val parsing = JSONObject.attemptToParse(bytes)
        require(parsing is JsonParsing.Parsed) { "Refusing to send JSON our consumers wouldn't accept: $parsing" }
        bytes
    }

    override fun decode(bytes: ByteArray): VALUE = when (val parsing = JSONObject.attemptToParse(bytes)) {
        is JsonParsing.Parsed -> serde.deserialize(parsing.value)
        is JsonParsing.Malformed -> throw IllegalArgumentException(parsing.reason)
    }

    override fun schemaInfo(): SchemaInfo = stringSchemaInfo
}

/*
 * An encoding failure is thrown as ValueEncodingFailed, which the producer adapter reads as a value it can't encode, so the message is refused as never published.
 * Text that isn't valid UTF-16, such as a lone surrogate, is refused rather than sent with a replacement character.
 */
private inline fun encoding(crossinline encode: () -> ByteArray): ByteArray = catchingFailures { encode() }.getOrElse { throw ValueEncodingFailed(it) }

// What Pulsar's own string schema declares, built here because the v5 client implementation isn't on a production module's classpath until the swap.
private val stringSchemaInfo = SchemaInfo.of("String", SchemaType.STRING, ByteArray(0), emptyMap())
