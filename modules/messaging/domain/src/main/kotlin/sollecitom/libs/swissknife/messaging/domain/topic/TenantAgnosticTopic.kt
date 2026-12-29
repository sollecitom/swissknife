package sollecitom.libs.swissknife.messaging.domain.topic

import sollecitom.libs.swissknife.core.domain.text.Name
import java.util.regex.Pattern

/** A topic template without a tenant. Use [withTenant] to bind it to a specific tenant. Equal when its name, namespace name and kind are. */
class TenantAgnosticTopic private constructor(val name: Name, val namespaceName: Name, val kind: Topic.Kind) {

    val protocol: Name get() = kind.protocol
    val fullName: Name = fullRawName(protocol, namespaceName, name)

    fun withTenant(tenant: Name): Topic = Topic.of(kind, Topic.Namespace(tenant, namespaceName), name)

    override fun equals(other: Any?) = this === other || other is TenantAgnosticTopic && name == other.name && namespaceName == other.namespaceName && kind == other.kind

    override fun hashCode() = 31 * (31 * name.hashCode() + namespaceName.hashCode()) + kind.hashCode()

    override fun toString() = fullName.value

    companion object {

        private const val EXPECTED_PARTS_COUNT = 4
        private val PROTOCOL_GROUP = Topic.Kind.known.joinToString(separator = "|", prefix = "(", postfix = ")") { it.protocol.value }
        private const val NAMESPACE_GROUP = "([\\w.=:\\-]+)"
        private const val NAME_GROUP = "([\\w.=:\\-]+)"
        private val PATTERN = "$PROTOCOL_GROUP://$NAMESPACE_GROUP/$NAME_GROUP"
        private val compiled by lazy { Pattern.compile(PATTERN) }

        /** Parses `<protocol>://<namespace>/<name>`. Refuses a protocol no known kind has, and anything else that doesn't match. */
        fun parse(rawTopic: String): TenantAgnosticTopic {

            require(rawTopic.count { it == Topic.SEPARATOR } < EXPECTED_PARTS_COUNT) { "Invalid topic. Maximum $EXPECTED_PARTS_COUNT parts are expected." }
            val matcher = compiled.matcher(rawTopic)
            if (!matcher.matches()) {
                error("Topic format '$rawTopic' does not match the expected pattern $PATTERN")
            }
            val kind = Topic.Kind.withProtocol(matcher.group(1).let(::Name))
            val namespaceName = matcher.group(2).let(::Name)
            val topicName = matcher.group(3).let(::Name)
            return of(kind, namespaceName, topicName)
        }

        /** The template of the kind whose protocol is [protocol]. Refuses a protocol no known kind has, and a namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun of(protocol: Name, namespaceName: Name, name: Name): TenantAgnosticTopic = of(Topic.Kind.withProtocol(protocol), namespaceName, name)

        /** The template of [kind] named [name] in the namespace [namespaceName]. Refuses a namespace or name containing `-:TOPIC:` or `-:ID:`, as [Topic.of] does. */
        fun of(kind: Topic.Kind, namespaceName: Name, name: Name): TenantAgnosticTopic {

            Topic.requireNoReservedSequence(part = "namespace", value = namespaceName)
            Topic.requireNoReservedSequence(part = "name", value = name)
            return TenantAgnosticTopic(name, namespaceName, kind)
        }

        fun fullRawName(protocol: Name, namespace: Name, name: Name): Name = buildString {
            append(protocol.value).append("://")
            append(namespace.value).append("/")
            append(name.value)
        }.let(::Name)

        /** The persistent template named [name] in the namespace [namespaceName]. Refuses a namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun persistent(namespaceName: Name, name: Name): TenantAgnosticTopic = of(Topic.Kind.Persistent, namespaceName, name)

        /** The non-persistent template named [name] in the namespace [namespaceName]. Refuses a namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun nonPersistent(namespaceName: Name, name: Name): TenantAgnosticTopic = of(Topic.Kind.NonPersistent, namespaceName, name)

        /** The scalable template named [name] in the namespace [namespaceName]. Refuses a namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun scalable(namespaceName: Name, name: Name): TenantAgnosticTopic = of(Topic.Kind.Scalable, namespaceName, name)
    }
}
