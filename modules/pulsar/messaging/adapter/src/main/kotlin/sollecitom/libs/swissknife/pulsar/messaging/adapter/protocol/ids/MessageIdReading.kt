package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

/** What reading a stored message ID gives: never an exception. */
internal sealed interface MessageIdReading {

    /** An ID in the format this version writes. */
    class Recognised(val id: PulsarMessageId) : MessageIdReading

    /** A well-formed envelope holding a format this version doesn't know, kept as text. */
    class Unrecognised(val id: UnrecognisedMessageId) : MessageIdReading

    /** A broken envelope, which no version can read; [reason] says what's broken, with the value made safe for logs. */
    class Refused(val reason: String) : MessageIdReading
}
