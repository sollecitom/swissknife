package sollecitom.libs.swissknife.pulsar.test.utils

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.apache.avro.Schema
import org.apache.pulsar.client.admin.PulsarAdmin
import org.apache.pulsar.common.policies.data.SchemaCompatibilityStrategy
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.utils.clientTopicName
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Ensures the tenant and namespace for a [Topic] exist, extracting tenant/namespace from the topic's metadata. */
fun PulsarAdmin.ensureTenantAndNamespaceExistForTopic(topic: Topic, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    ensureTenantAndNamespaceExist(tenant = topic.namespace.tenant.value, namespace = topic.namespace.name.value, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
}

/** Ensures the scalable [topic] exists with its tenant and namespace, with [segmentsCount] initial segments if it's created. Refuses, before contacting the broker, a kind of topic this client can't address. */
fun PulsarAdmin.ensureTopicExists(topic: Topic, segmentsCount: Int = 1, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    val topicName = topic.clientTopicName()
    ensureTenantAndNamespaceExistForTopic(topic = topic, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
    ensureTopicExists(fullyQualifiedTopic = topicName, segmentsCount = segmentsCount)
}

/** Ensures a topic exists with its tenant, namespace, and Avro schema all provisioned. Refuses, before contacting the broker, a kind of topic this client can't address. */
fun PulsarAdmin.ensureTopicExistsWithSchema(topic: Topic, schema: Schema, segmentsCount: Int = 1, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    val topicName = topic.clientTopicName()
    ensureTopicExists(topic = topic, segmentsCount = segmentsCount, allowTopicCreation = allowTopicCreation, isAllowAutoUpdateSchema = isAllowAutoUpdateSchema, schemaValidationEnforced = schemaValidationEnforced, schemaCompatibilityStrategy = schemaCompatibilityStrategy)
    registerSchema(fullyQualifiedTopic = topicName, schema = schema)
}


/**
 * Runs [produce], then waits until the broker has dispatched to [subscription]'s consumers of [topic]: once they're connected, their available permits fall below what they
 * were before [produce] ran. So a test can disrupt the broker knowing a message is already in the consumer's receive queue, without a fixed wait.
 */
suspend fun PulsarAdmin.dispatching(topic: Topic, subscription: Name, timeout: Duration = 60.seconds, produce: suspend () -> Unit) {

    val before = grantedPermits(topic, subscription, timeout)
    produce()
    withTimeout(timeout) {
        while ((availablePermits(topic, subscription) ?: before) >= before) delay(DISPATCH_POLLING_PERIOD)
    }
}

/**
 * Waits until [subscription]'s consumers of [topic] are connected and have asked the broker for messages, then returns the permits they hold, summed. Before anything is
 * delivered, that is what their receive queues asked for, so a test can read the queue a consumer runs with from the broker's side.
 */
suspend fun PulsarAdmin.grantedPermits(topic: Topic, subscription: Name, timeout: Duration = 60.seconds): Int = withTimeout(timeout) {

    var permits = availablePermits(topic, subscription)
    while (permits == null || permits == 0) {
        delay(DISPATCH_POLLING_PERIOD)
        permits = availablePermits(topic, subscription)
    }
    permits
}

// The permits every connected consumer of the subscription has left, summed; null while none is connected.
private fun PulsarAdmin.availablePermits(topic: Topic, subscription: Name): Int? = scalableTopics().getStats(topic.clientTopicName()).subscriptions[subscription.value]?.consumers?.filter { it.isConnected }?.takeIf { it.isNotEmpty() }?.sumOf { it.availablePermits }

private val DISPATCH_POLLING_PERIOD = 100.milliseconds
