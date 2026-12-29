package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import sollecitom.libs.swissknife.messaging.domain.message.Message
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/**
 * A message's position on its topic: its [segment], the [ledger] and [entry] that store it, and its [batchIndex] within the entry (-1 when it isn't batched).
 * Its partition is its segment. Ordered by ledger, entry, segment, batch index, then topic (by protocol, tenant, namespace, then name), so two IDs compare equal only when
 * they're equal. Equal when every field is.
 */
internal class PulsarMessageId(override val topic: Topic, val segment: Long, val ledger: Long, val entry: Long, val batchIndex: Int) : Message.Id {

    init {
        require(segment >= 0) { "A segment is never negative: $segment" }
        require(ledger >= 0) { "A ledger is never negative: $ledger" }
        require(entry >= 0) { "An entry is never negative: $entry" }
        require(batchIndex >= NOT_BATCHED) { "A batch index is at least $NOT_BATCHED: $batchIndex" }
    }

    override val partition: Topic.Partition = Topic.Partition.of(segment)
    override val stringRepresentation = "(segment: $segment, ledger: $ledger, entry: $entry, batch: $batchIndex)"

    override fun compareTo(other: Message.Id): Int {

        if (other !is PulsarMessageId) error("Cannot compare a PulsarMessageId with a ${other::class.java.name}")
        return compareValuesBy(this, other, PulsarMessageId::ledger, PulsarMessageId::entry, PulsarMessageId::segment, PulsarMessageId::batchIndex, { it.topic.protocol.value }, { it.topic.namespace.tenant.value }, { it.topic.namespace.name.value }, { it.topic.name.value })
    }

    override fun equals(other: Any?) = this === other || other is PulsarMessageId && topic == other.topic && segment == other.segment && ledger == other.ledger && entry == other.entry && batchIndex == other.batchIndex

    override fun hashCode(): Int {

        var result = topic.hashCode()
        result = 31 * result + segment.hashCode()
        result = 31 * result + ledger.hashCode()
        result = 31 * result + entry.hashCode()
        return 31 * result + batchIndex
    }

    override fun toString() = "$topic$stringRepresentation"

    companion object {
        const val NOT_BATCHED = -1
    }
}
