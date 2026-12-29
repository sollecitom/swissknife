package sollecitom.libs.swissknife.pulsar.utils

import sollecitom.libs.swissknife.messaging.domain.topic.Topic

/** The name this Pulsar client addresses the topic by. Refuses a kind of topic the client can't address, naming the kind it accepts: Pulsar's v5 client addresses scalable topics. */
fun Topic.clientTopicName(): String {

    require(kind == Topic.Kind.Scalable) { "Topic '${fullName.value}' is ${kind.protocol.value}://, which this Pulsar client doesn't support: it accepts ${Topic.Kind.Scalable.protocol.value}:// topics" }
    return fullName.value
}
