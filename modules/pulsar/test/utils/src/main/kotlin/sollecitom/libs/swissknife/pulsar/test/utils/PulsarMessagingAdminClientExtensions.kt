package sollecitom.libs.swissknife.pulsar.test.utils

import org.apache.avro.Schema
import org.apache.pulsar.client.admin.PulsarAdmin
import org.apache.pulsar.common.policies.data.SchemaCompatibilityStrategy
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName

/** Ensures the tenant and namespace for a [Topic] exist, extracting tenant/namespace from the topic's metadata. */
fun PulsarAdmin.ensureTenantAndNamespaceExistForTopic(topic: Topic, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    ensureTenantAndNamespaceExist(tenant = topic.namespace.tenant.value, namespace = topic.namespace.name.value, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
}

/** Ensures [topic] exists with its tenant and namespace. Refuses, before contacting the broker, a kind of topic this client can't address. */
fun PulsarAdmin.ensureTopicExists(topic: Topic, partitionsCount: Int = 1, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    val topicName = topic.clientTopicName()
    ensureTenantAndNamespaceExistForTopic(topic = topic, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
    ensureTopicExists(fullyQualifiedTopic = topicName, partitionsCount = partitionsCount)
}

/** Ensures a topic exists with its tenant, namespace, and Avro schema all provisioned. Refuses, before contacting the broker, a kind of topic this client can't address. */
fun PulsarAdmin.ensureTopicExistsWithSchema(topic: Topic, schema: Schema, partitionsCount: Int = 1, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    val topicName = topic.clientTopicName()
    ensureTopicExists(topic = topic, partitionsCount = partitionsCount, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
    registerSchema(fullyQualifiedTopic = topicName, schema = schema)
}

