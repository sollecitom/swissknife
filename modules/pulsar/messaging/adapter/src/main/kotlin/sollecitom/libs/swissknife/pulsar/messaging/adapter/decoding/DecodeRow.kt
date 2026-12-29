package sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding

/**
 * A row of the decoding table: one way decoding a message can end, named by its [label] in the design's table, with a fixed [description] that never quotes the message.
 * Rows 10 and 11, the runtime's fatal failures, have no entry: `suspendCatchingFailures` rethrows them, so they never reach the classifier.
 */
internal enum class DecodeRow(val label: String, val description: String) {

    NO_WRITER_SCHEMA("1", "the writer schema is missing or deleted, so the value arrived as bytes"),
    NULL_VALUE("2", "the message has no value"),
    TRUNCATED("3", "the bytes end before the writer schema does"),
    BAD_VARINT("4", "a number is encoded longer than its type allows"),
    INDEX_OUT_OF_RANGE("5", "a union branch or an enum index is out of range"),
    MALFORMED_DATA("6", "a length, a block size or a block count is negative or invalid"),
    COLLECTION_LIMIT("7", "a collection holds more items than this heap's limit allows"),
    SCHEMA_OR_CODE("8", "an Avro failure that depends on the schema or the code"),
    BEYOND_ANY_JVM("9", "a length or count is larger than any JVM can hold"),
    FAST_READER("12", "the fast reader can't handle the writer schema"),
    SCHEMA_FETCH("13", "fetching the writer schema failed"),
    SCHEMA_FETCH_CONNECTION("14", "the connection closed while fetching the writer schema"),
    UNCLEAR_SERIALIZATION("15", "Pulsar reported a serialization failure without a cause"),
    UNPARSEABLE_WRITER_SCHEMA("16", "the writer schema can't be parsed"),
    READER_CACHE("17", "loading the reader for the writer schema failed"),
    NOT_UTF8("J1", "the bytes aren't UTF-8"),
    NOT_JSON("J2", "the text isn't JSON"),
    JSON_LIMIT("J3", "the JSON is over a parsing limit"),
    JSON_POLICY("J4", "the JSON is refused on policy: a repeated name or a lone surrogate"),
    NOT_AN_OBJECT("J5", "the JSON value isn't an object");

    override fun toString() = "row $label ($description)"
}
