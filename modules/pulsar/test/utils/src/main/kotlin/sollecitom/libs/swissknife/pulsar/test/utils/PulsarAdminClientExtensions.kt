package sollecitom.libs.swissknife.pulsar.test.utils

import org.apache.avro.Schema
import org.apache.pulsar.client.admin.PulsarAdmin
import org.apache.pulsar.client.admin.PulsarAdminException
import org.apache.pulsar.common.policies.data.AutoTopicCreationOverride
import org.apache.pulsar.common.policies.data.SchemaCompatibilityStrategy
import org.apache.pulsar.common.policies.data.TenantInfo
import org.apache.pulsar.common.policies.data.TopicType
import org.apache.pulsar.common.schema.SchemaInfo
import org.apache.pulsar.common.schema.SchemaType
import org.apache.pulsar.client.api.v5.schema.Schema as PulsarSchema

/** Creates the scalable topic [fullyQualifiedTopic] (`topic://tenant/namespace/name`) with [numberOfSegments] initial segments. */
fun PulsarAdmin.createTopic(fullyQualifiedTopic: String, numberOfSegments: Int = 1) {

    require(numberOfSegments >= 1) { "A scalable topic has at least one segment: $numberOfSegments" }
    scalableTopics().createScalableTopic(fullyQualifiedTopic, numberOfSegments)
}

fun PulsarAdmin.createTenant(tenant: String) = tenants().createTenant(tenant, TenantInfo.builder().allowedClusters(clusters().clusters.toSet()).build())

fun PulsarAdmin.createNamespace(tenant: String, namespace: String) = namespaces().createNamespace("$tenant/$namespace")

/** Configures a Pulsar namespace with topic creation, schema update, and compatibility policies. */
fun PulsarAdmin.configureNamespace(tenant: String, namespace: String, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    val tenantNamespace = "$tenant/$namespace"
    namespaces().setAutoTopicCreation(tenantNamespace, autoTopicCreation(allowTopicCreation))
    namespaces().setIsAllowAutoUpdateSchema(tenantNamespace, isAllowAutoUpdateSchema, null)
    namespaces().setSchemaValidationEnforced(tenantNamespace, schemaValidationEnforced)
    namespaces().setSchemaCompatibilityStrategy(tenantNamespace, schemaCompatibilityStrategy)
}

private fun autoTopicCreation(allowTopicCreation: Boolean): AutoTopicCreationOverride = AutoTopicCreationOverride.builder()
    .allowAutoTopicCreation(allowTopicCreation)
    .apply { if (allowTopicCreation) topicType(TopicType.PARTITIONED.toString()).defaultNumPartitions(1) }
    .build()

/** Creates a tenant, namespace, and configures namespace policies in a single call. */
fun PulsarAdmin.createTenantAndNamespace(tenantId: String, namespace: String, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    createTenant(tenantId)
    createNamespace(tenantId, namespace)
    configureNamespace(tenantId, namespace, allowTopicCreation, isAllowAutoUpdateSchema, schemaValidationEnforced, schemaCompatibilityStrategy)
}

/** Idempotently ensures a tenant and namespace exist, configuring the namespace if newly created. */
fun PulsarAdmin.ensureTenantAndNamespaceExist(tenant: String, namespace: String, allowTopicCreation: Boolean = false, isAllowAutoUpdateSchema: Boolean = false, schemaValidationEnforced: Boolean = true, schemaCompatibilityStrategy: SchemaCompatibilityStrategy = SchemaCompatibilityStrategy.BACKWARD_TRANSITIVE) {

    ensureTenantExists(tenant)
    val newNamespaceWasCreated = ensureNamespaceExists(tenant, namespace)
    if (newNamespaceWasCreated) {
        configureNamespace(tenant, namespace, allowTopicCreation, isAllowAutoUpdateSchema, schemaValidationEnforced, schemaCompatibilityStrategy)
    }
}

/** Idempotently ensures a tenant exists. Returns true if a new tenant was created. */
fun PulsarAdmin.ensureTenantExists(tenantId: String): Boolean = try {
    createTenant(tenantId)
    true
} catch (error: PulsarAdminException.ConflictException) {
    false
}

/** Idempotently ensures a namespace exists. Returns true if a new namespace was created. */
fun PulsarAdmin.ensureNamespaceExists(tenantId: String, namespace: String): Boolean = try {
    createNamespace(tenantId, namespace)
    true
} catch (error: PulsarAdminException.ConflictException) {
    false
}

/** Idempotently ensures the scalable topic exists, with [segmentsCount] initial segments if it's created. Returns true if a new topic was created. */
fun PulsarAdmin.ensureTopicExists(fullyQualifiedTopic: String, segmentsCount: Int = 1): Boolean = try {
    createTopic(fullyQualifiedTopic, segmentsCount)
    true
} catch (error: PulsarAdminException.ConflictException) {
    false
}

/** Registers an Avro schema on a topic. Throws [PulsarIncompatibleSchemaChangeException] on compatibility violations. */
fun PulsarAdmin.registerSchema(fullyQualifiedTopic: String, schema: Schema) = register(fullyQualifiedTopic, schema)

/** Registers a Pulsar v5 schema on a topic. Throws [PulsarIncompatibleSchemaChangeException] on compatibility violations. */
fun PulsarAdmin.registerSchema(fullyQualifiedTopic: String, schema: PulsarSchema<*>) = register(fullyQualifiedTopic, schema)

/** Ensures a topic exists and registers an Avro schema on it. */
fun PulsarAdmin.ensureSchemaOnTopic(schema: Schema, fullyQualifiedTopic: String, segmentsCount: Int = 1) {

    ensureTopicExists(fullyQualifiedTopic, segmentsCount)
    registerSchema(fullyQualifiedTopic, schema)
}

fun PulsarAdmin.ensureSchemaOnTopic(schema: PulsarSchema<*>, fullyQualifiedTopic: String, segmentsCount: Int = 1) {

    ensureTopicExists(fullyQualifiedTopic, segmentsCount)
    registerSchema(fullyQualifiedTopic, schema)
}

private fun PulsarAdmin.register(topic: String, schema: Schema) = register(topic, schema.toPulsarSchemaInfo())

private fun PulsarAdmin.register(topic: String, schema: PulsarSchema<*>) = register(topic, schema.schemaInfo().let { SchemaInfo.builder().name(it.name()).type(SchemaType.valueOf(it.type().name)).schema(it.schema()).properties(it.properties()).build() })

private fun PulsarAdmin.register(topic: String, schemaInfo: SchemaInfo) = try {
    schemas().createSchema(topic, schemaInfo)
} catch (e: PulsarAdminException) {
    when (e.statusCode) {
        incompatibleSchemaErrorCode -> throw PulsarIncompatibleSchemaChangeException(e)
        else -> throw e
    }
}

private fun Schema.toPulsarSchemaInfo(): SchemaInfo = SchemaInfo.builder().name(fullName).type(SchemaType.AVRO).schema(toString().toByteArray()).build()