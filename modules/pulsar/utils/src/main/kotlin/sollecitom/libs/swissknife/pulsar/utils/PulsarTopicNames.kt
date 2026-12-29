package sollecitom.libs.swissknife.pulsar.utils

import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/** The name this Pulsar client addresses the topic by. Refuses a kind of topic the client can't address, naming the kinds it accepts. */
fun Topic.clientTopicName(): String {

    require(kind == Topic.Kind.Persistent || kind == Topic.Kind.NonPersistent) { "Topic '${fullName.value}' is ${kind.protocol.value}://, which this Pulsar client doesn't support: it accepts ${Topic.Kind.Persistent.protocol.value}:// or ${Topic.Kind.NonPersistent.protocol.value}:// topics" }
    return fullName.value
}
