package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol

import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.LineageReading
import sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids.SegmentPositionCodec

/** Writes a message's lineage, its parent and originating IDs, as protocol properties, and reads them back. */
internal object MessageContextPropertiesSerde {

    private val parentMessageIdProperty = ProtocolProperties.contextualize("MESSAGE-CONTEXT-PARENT-MESSAGE-ID")
    private val originatingMessageIdProperty = ProtocolProperties.contextualize("MESSAGE-CONTEXT-ORIGINATING-MESSAGE-ID")

    fun serialize(context: Message.Context): Map<String, String> = buildMap {

        context.parentMessageId?.let {
            put(parentMessageIdProperty, SegmentPositionCodec.write(it))
        }
        context.originatingMessageId?.let {
            put(originatingMessageIdProperty, SegmentPositionCodec.write(it))
        }
    }

    /** What the lineage properties among [properties] give: a readable context, or why no version can ever read them (rows L1 and L2). */
    fun lineage(properties: Map<String, String>): LineageReading = LineageReading.of(parent = properties[parentMessageIdProperty], originating = properties[originatingMessageIdProperty])
}