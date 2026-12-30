package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import sollecitom.libs.swissknife.messaging.domain.text.OutsideText
import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/**
 * An ID in a format this version doesn't know, such as a later version's, kept as its whole original [text] so writing it emits it verbatim. Its string representation is the
 * text made safe for logs, since it came from outside.
 * Equal and ordered by text; comparing it with an ID of another kind fails.
 */
internal class UnrecognisedMessageId(override val topic: Topic, val text: String) : Message.Id {

    override val partition: Topic.Partition? get() = null
    override val stringRepresentation get() = OutsideText.forLogs(text)

    override fun compareTo(other: Message.Id): Int {

        if (other !is UnrecognisedMessageId) error("Cannot compare an UnrecognisedMessageId with a ${other::class.java.name}")
        return text.compareTo(other.text)
    }

    override fun equals(other: Any?) = this === other || other is UnrecognisedMessageId && text == other.text

    override fun hashCode() = text.hashCode()

    override fun toString() = OutsideText.forLogs(text)
}
