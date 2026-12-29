package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.schema.GenericRecord
import org.apache.pulsar.client.api.v5.schema.SchemaType
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.json.parsing.attemptToParse
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import org.apache.avro.generic.GenericRecord as AvroRecord

/** Decodes a received v5 message into its raw value, classifying every way that can fail (the design's decoding table); mapping to the domain type comes after, and separately. */
internal object PulsarMessageDecoding {

    /**
     * Decodes a message received under `Schema.autoConsume()`, which decodes with the writer's own schema. The runtime's fatal failures pass through, since
     * `suspendCatchingFailures` rethrows them; everything else is a [PulsarDecoding].
     */
    suspend fun avro(message: Message<GenericRecord>): PulsarDecoding<AvroRecord> = suspendCatchingFailures { decodedAvro(message) }.getOrElse(PulsarDecodeFailure::classify)

    /**
     * Decodes a message received under `Schema.string()` from its bytes, never through `value()`, whose string decoding would replace invalid UTF-8 instead of refusing it.
     * Bytes that aren't UTF-8 or aren't JSON are undecodable; JSON over a limit, refused on policy, or not an object is retried, since a laxer parser or a code change could read it.
     * Anything else that fails is unmatched, so it's retried loudly; the runtime's fatal failures, a stack overflow while parsing among them, pass through.
     */
    fun json(message: Message<*>): PulsarDecoding<JSONObject> = catchingFailures { decodedJson(message) }.getOrElse { PulsarDecoding.Unmatched(it) }

    // Every call on the value is inside the catch, since any of them may decode lazily.
    private fun decodedAvro(message: Message<GenericRecord>): PulsarDecoding<AvroRecord> {

        val value: GenericRecord = message.value() ?: return PulsarDecoding.Undecodable(DecodeRow.NULL_VALUE)
        return when (val type = value.schemaType()) {
            SchemaType.AVRO -> (value.nativeObject() as? AvroRecord)?.let { PulsarDecoding.Decoded(it) } ?: PulsarDecoding.Unmatched(IllegalStateException("An Avro value's native object isn't an Avro record"))
            SchemaType.BYTES -> PulsarDecoding.Undecodable(DecodeRow.NO_WRITER_SCHEMA)
            else -> PulsarDecoding.Unmatched(IllegalStateException("The writer schema is of type $type, not Avro"))
        }
    }

    private fun decodedJson(message: Message<*>): PulsarDecoding<JSONObject> {

        val bytes = message.data()
        if (bytes.isEmpty()) return PulsarDecoding.Undecodable(if (message.hasNullValue()) DecodeRow.NULL_VALUE else DecodeRow.NOT_JSON)
        return when (val parsing = JSONObject.attemptToParse(bytes)) {
            is JsonParsing.Parsed -> PulsarDecoding.Decoded(parsing.value)
            is JsonParsing.Malformed -> when (parsing.kind) {
                JsonParsing.Malformed.Kind.NotUtf8 -> PulsarDecoding.Undecodable(DecodeRow.NOT_UTF8)
                JsonParsing.Malformed.Kind.NotJson -> PulsarDecoding.Undecodable(DecodeRow.NOT_JSON)
                JsonParsing.Malformed.Kind.LimitExceeded -> PulsarDecoding.Retry(DecodeRow.JSON_LIMIT, failure = null)
                JsonParsing.Malformed.Kind.RefusedByPolicy -> PulsarDecoding.Retry(DecodeRow.JSON_POLICY, failure = null)
                JsonParsing.Malformed.Kind.NotAnObject, JsonParsing.Malformed.Kind.NotAnArray -> PulsarDecoding.Retry(DecodeRow.NOT_AN_OBJECT, failure = null)
            }
        }
    }

    /* A message flagged as having no value decodes to null; with no bytes either way, a failure to tell counts as an empty value, which is skipped as not JSON. */
    private fun Message<*>.hasNullValue() = catchingFailures { value() == null }.getOrDefault(false)
}
