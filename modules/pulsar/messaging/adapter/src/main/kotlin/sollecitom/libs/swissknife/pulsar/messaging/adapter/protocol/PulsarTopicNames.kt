package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol

import sollecitom.libs.swissknife.messaging.domain.topic.Topic

private val partitionSuffix = Regex("-partition-\\d+$")

/** The topic a Pulsar topic name belongs to: a partition's name (`…-partition-3`) gives its partitioned topic. */
internal fun String.asTopicWithoutPartition(): Topic = replace(partitionSuffix, "").let(Topic::parse)
