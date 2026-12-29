package sollecitom.libs.swissknife.messaging.test.utils.topic

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.messaging.domain.topic.TenantAgnosticTopic
import sollecitom.libs.swissknife.messaging.domain.topic.Topic

context(randomGenerator: RandomGenerator)
fun Topic.Companion.create(kind: Topic.Kind = Topic.Kind.Persistent, tenant: Name = Name.random(), namespaceName: Name = Name.random(), namespace: Topic.Namespace = Topic.Namespace(tenant = tenant, name = namespaceName), name: Name = Name.random()): Topic = of(kind, namespace, name)

context(randomGenerator: RandomGenerator)
fun TenantAgnosticTopic.Companion.create(kind: Topic.Kind = Topic.Kind.Persistent, namespaceName: Name = Name.random(), name: Name = Name.random()) = TenantAgnosticTopic.of(kind = kind, namespaceName = namespaceName, name = name)