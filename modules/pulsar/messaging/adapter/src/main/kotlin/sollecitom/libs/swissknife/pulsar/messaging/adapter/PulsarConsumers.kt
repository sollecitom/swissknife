package sollecitom.libs.swissknife.pulsar.messaging.adapter

import org.apache.pulsar.client.api.v5.Message
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.api.v5.schema.GenericRecord
import org.apache.pulsar.client.api.v5.schema.Schema
import org.json.JSONObject
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration.defaultConsumerCustomization
import sollecitom.libs.swissknife.messaging.domain.partitioning.PartitionAssignmentChange
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarPartitionAssignmentAwareMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarSharedMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer.PulsarStreamMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.DecodeRow
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.PulsarDecoding
import sollecitom.libs.swissknife.pulsar.messaging.adapter.decoding.PulsarMessageDecoding
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName
import java.time.Duration
import org.apache.avro.Schema as AvroSchema

/**
 * An ordered consumer of Avro values on [topics], one Stream consumer per topic, receiving under `Schema.autoConsume()`: Pulsar decodes each message with its writer's schema, and
 * [read] maps the message's bytes, given that writer schema, to a value when the value is first read. Undecodable messages are skipped, and anything that could decode later is
 * retried in place, under [options]. [customize] runs after the adapter's own settings. Refuses a topic of a kind this client can't address, and a client built without a
 * message size limit, as producers do: it's one term of the consumer's memory bound, with the broker's limit.
 */
fun <VALUE> PulsarClient.newAvroMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, read: (bytes: ByteArray, writerSchema: AvroSchema) -> VALUE, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<GenericRecord>.() -> StreamConsumerBuilder<GenericRecord> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return streamConsumer(topics, consumerName, subscriptionName, Schema.autoConsume(), options, customize, decode = PulsarMessageDecoding::avro) { message, writerRecord -> read(message.data(), writerRecord.schema) }
}

/**
 * An ordered consumer of JSON values on [topics], one Stream consumer per topic, reading each message's bytes as strict JSON, and mapping the object with [read] when the value
 * is first read. Otherwise as [newAvroMessageConsumer].
 */
fun <VALUE> PulsarClient.newJsonMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, read: (JSONObject) -> VALUE, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<String>.() -> StreamConsumerBuilder<String> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return streamConsumer(topics, consumerName, subscriptionName, Schema.string(), options, customize, decode = { PulsarMessageDecoding.json(it) }) { _, json -> read(json) }
}

/**
 * An ordered consumer of [schema]'s values on [topics]. Pulsar's own decoding isn't classified for this schema, so a message with no value is skipped and any other decoding
 * failure is retried in place, loudly. Otherwise as [newAvroMessageConsumer].
 */
fun <VALUE : Any> PulsarClient.newMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, schema: Schema<VALUE>, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<VALUE>.() -> StreamConsumerBuilder<VALUE> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return streamConsumer(topics, consumerName, subscriptionName, schema, options, customize, decode = ::decodedByPulsar) { _, value -> value }
}

/**
 * An ordered consumer of [schema]'s values on [topics], as [newMessageConsumer], that also reports which partitions it holds; on a scalable topic a partition is a segment. Its
 * promises, for each partition:
 * 1. events alternate, starting with `PartitionAssigned`;
 * 2. `PartitionAssigned` is emitted before `receive()` hands over any message of the partition that follows it. That's emission order only: a collector on another coroutine can
 *    see the event after the message, so load per-partition state lazily, keyed by the message's `id.partition`, and treat the events as hints to drop state;
 * 3. `PartitionUnassigned` comes once the partition has left this consumer and every message of it `receive()` handed over is acknowledged, at most a second later, and no
 *    message of it is handed over after, until it's assigned again. A message Pulsar still delivers after that is assigned again first, and unassigned again once acknowledged;
 * 4. `stop()` unassigns every partition still held, once the consumer is closed.
 *
 * The flow has no replay: collect it before `start()`. It needs a broker that gives each segment one consumer (`scalableTopicEntryBucketBudget=1` and
 * `scalableTopicEntryBucketMaxPerSegment=1`): assigned only some of a segment's key buckets, it closes and fails readiness, naming the segment and the settings. It reaches
 * Pulsar's internal assignment listener, so if that can't be resolved `start()` fails with [PulsarClientUnsupported], and if it fails once running the consumer closes and fails
 * readiness, naming the cause. On a broker that shares segments by key, caches kept per partition need keying by key.
 */
fun <VALUE : Any> PulsarClient.newPartitionAssignmentAwareMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, schema: Schema<VALUE>, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: StreamConsumerBuilder<VALUE>.() -> StreamConsumerBuilder<VALUE> = { defaultConsumerCustomization() }): ReadinessAwarePartitionAssignmentAwareMessageConsumer<VALUE> {

    return PulsarPartitionAssignmentAwareMessageConsumer.of { report -> streamConsumer(topics, consumerName, subscriptionName, schema, options, customize, decode = ::decodedByPulsar, reportAssignment = report) { _, value -> value } }
}

/**
 * A shared consumer of Avro values on [topics], one Queue consumer per topic: unordered, each message acknowledged on its own, for callers that share work rather than keep order.
 * Each topic's consumer prefetches the [options]' [receive queue][PulsarStreamConsumerOptions.receiveQueueSize] unless [customize] says otherwise. Decoding, skipping and retrying are the ordered consumer's.
 */
fun <VALUE> PulsarClient.newSharedAvroMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, read: (bytes: ByteArray, writerSchema: AvroSchema) -> VALUE, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: QueueConsumerBuilder<GenericRecord>.() -> QueueConsumerBuilder<GenericRecord> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return sharedConsumer(topics, consumerName, subscriptionName, Schema.autoConsume(), options, customize, decode = PulsarMessageDecoding::avro) { message, writerRecord -> read(message.data(), writerRecord.schema) }
}

/** A shared consumer of JSON values on [topics]: as [newSharedAvroMessageConsumer], reading JSON as [newJsonMessageConsumer] does. */
fun <VALUE> PulsarClient.newSharedJsonMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, read: (JSONObject) -> VALUE, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: QueueConsumerBuilder<String>.() -> QueueConsumerBuilder<String> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return sharedConsumer(topics, consumerName, subscriptionName, Schema.string(), options, customize, decode = { PulsarMessageDecoding.json(it) }) { _, json -> read(json) }
}

/** A shared consumer of [schema]'s values on [topics]: as [newSharedAvroMessageConsumer], decoding as [newMessageConsumer] does. */
fun <VALUE : Any> PulsarClient.newSharedMessageConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, schema: Schema<VALUE>, options: PulsarStreamConsumerOptions = PulsarStreamConsumerOptions(), customize: QueueConsumerBuilder<VALUE>.() -> QueueConsumerBuilder<VALUE> = { defaultConsumerCustomization() }): ReadinessAwareMessageConsumer<VALUE> {

    return sharedConsumer(topics, consumerName, subscriptionName, schema, options, customize, decode = ::decodedByPulsar) { _, value -> value }
}

// The adapter's own settings come first, so the customiser's win: acknowledgements are flushed at once, with no receipt.
private fun <RAW, DECODED : Any, VALUE> PulsarClient.streamConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, schema: Schema<RAW>, options: PulsarStreamConsumerOptions, customize: StreamConsumerBuilder<RAW>.() -> StreamConsumerBuilder<RAW>, decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>, reportAssignment: ((PartitionAssignmentChange) -> Unit)? = null, read: (Message<RAW>, DECODED) -> VALUE): ReadinessAwareMessageConsumer<VALUE> {

    topics.forEach { it.clientTopicName() }
    requiredMessageSizeLimit()
    val creationCloseWait = creationCloseWait()
    return PulsarStreamMessageConsumer(topics = topics, name = consumerName, subscriptionName = subscriptionName, options = options, creationCloseWait = creationCloseWait, decode = decode, read = read, reportAssignment = reportAssignment, newBuilder = { topic ->
        newStreamConsumer(schema).topic(topic.clientTopicName()).subscriptionName(subscriptionName.value).consumerName(consumerName.value).acknowledgmentGroupTime(Duration.ZERO).customize()
    })
}

private fun <RAW, DECODED : Any, VALUE> PulsarClient.sharedConsumer(topics: Set<Topic>, consumerName: Name, subscriptionName: Name, schema: Schema<RAW>, options: PulsarStreamConsumerOptions, customize: QueueConsumerBuilder<RAW>.() -> QueueConsumerBuilder<RAW>, decode: suspend (Message<RAW>) -> PulsarDecoding<DECODED>, read: (Message<RAW>, DECODED) -> VALUE): ReadinessAwareMessageConsumer<VALUE> {

    topics.forEach { it.clientTopicName() }
    requiredMessageSizeLimit()
    val creationCloseWait = creationCloseWait()
    return PulsarSharedMessageConsumer(topics = topics, name = consumerName, subscriptionName = subscriptionName, options = options, creationCloseWait = creationCloseWait, decode = decode, read = read, newBuilder = { topic ->
        newQueueConsumer(schema).topic(topic.clientTopicName()).subscriptionName(subscriptionName.value).consumerName(consumerName.value).acknowledgmentGroupTime(Duration.ZERO).receiverQueueSize(options.receiveQueueSize).customize()
    })
}

private suspend fun <VALUE : Any> decodedByPulsar(message: Message<VALUE>): PulsarDecoding<VALUE> = suspendCatchingFailures { message.value() }.fold(
    onSuccess = { value -> value?.let { PulsarDecoding.Decoded(it) } ?: PulsarDecoding.Undecodable(DecodeRow.NULL_VALUE) },
    onFailure = { PulsarDecoding.Unmatched(it) },
)

