package sollecitom.libs.swissknife.pulsar.messaing.test.utils

import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName
import sollecitom.libs.swissknife.pulsar.test.utils.registerSchema
import org.apache.avro.Schema
import org.apache.pulsar.client.admin.PulsarAdmin

/** Registers [schema] on [topic]. Refuses a kind of topic this client can't address. */
fun PulsarAdmin.registerSchema(topic: Topic, schema: Schema) = registerSchema(topic.clientTopicName(), schema)
