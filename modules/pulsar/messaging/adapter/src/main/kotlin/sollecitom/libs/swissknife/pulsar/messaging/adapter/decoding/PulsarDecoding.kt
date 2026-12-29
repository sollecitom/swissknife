package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

/**
 * What decoding a received message gives: never an exception. `receive()` hands over [Decoded], skips [Undecodable] under the held-skip rule, and re-attempts [Retry] and
 * [Unmatched], the latter loudly, since it means a gap in the table.
 */
internal sealed interface PulsarDecoding<out RAW : Any> {

    /** The value decoded: the writer's Avro record, or the JSON object. */
    class Decoded<out RAW : Any>(val raw: RAW) : PulsarDecoding<RAW>

    /** No environment could ever decode it, for the reason [row] names. */
    class Undecodable(val row: DecodeRow) : PulsarDecoding<Nothing>

    /** More resources, a configuration change or a code fix could decode it, for the reason [row] names; [failure] is what decoding threw, if it threw. */
    class Retry(val row: DecodeRow, val failure: Throwable?) : PulsarDecoding<Nothing>

    /** No row of the table matches [failure]: it's retried, and reported as an unclassified decode failure so the gap is seen. */
    class Unmatched(val failure: Throwable) : PulsarDecoding<Nothing>
}
