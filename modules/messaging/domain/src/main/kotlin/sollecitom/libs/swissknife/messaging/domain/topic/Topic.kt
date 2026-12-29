package sollecitom.libs.swissknife.messaging.domain.topic

import sollecitom.libs.swissknife.core.domain.text.Name
import java.util.regex.Pattern

/** A topic: what [kind] it is, the [namespace] it lives in, and its [name]. Equal when all three are. */
class Topic private constructor(val kind: Kind, val namespace: Namespace, val name: Name) {

    val protocol: Name get() = kind.protocol
    val fullName: Name = fullRawName(protocol, namespace, name)

    override fun toString() = fullName.value

    override fun equals(other: Any?) = this === other || other is Topic && kind == other.kind && namespace == other.namespace && name == other.name

    override fun hashCode() = 31 * (31 * kind.hashCode() + namespace.hashCode()) + name.hashCode()

    /** What kind of topic this is; each kind names its protocol. */
    sealed interface Kind {

        val protocol: Name

        /** A partitioned topic whose messages are stored. */
        data object Persistent : Kind {
            override val protocol = Name("persistent")
        }

        /** A partitioned topic whose messages aren't stored. */
        data object NonPersistent : Kind {
            override val protocol = Name("non-persistent")
        }

        /** A topic that splits and merges segments with load, keeping each segment in order. */
        data object Scalable : Kind {
            override val protocol = Name("topic")
        }

        /** A kind a later version knows and this one doesn't, kept by its [protocol]; met only when reading another message's lineage. Equal when the protocols are. */
        class Unrecognised private constructor(override val protocol: Name) : Kind {

            override fun equals(other: Any?) = this === other || other is Unrecognised && protocol == other.protocol

            override fun hashCode() = protocol.hashCode()

            override fun toString() = "Unrecognised(${protocol.value})"

            internal companion object {

                fun of(protocol: Name): Unrecognised {

                    require(Kind.known.none { it.protocol == protocol }) { "Protocol '${protocol.value}' names a known kind" }
                    return Unrecognised(protocol)
                }
            }
        }

        companion object {

            /** Every kind this version knows. */
            internal val known: Set<Kind> = setOf(Persistent, NonPersistent, Scalable)

            /** The kind whose protocol is [protocol]. Refuses a protocol no known kind has, naming the accepted ones. */
            internal fun withProtocol(protocol: Name): Kind = known.firstOrNull { it.protocol == protocol } ?: error("Unknown topic protocol '${protocol.value}': accepts ${known.joinToString { "'${it.protocol.value}'" }}")
        }
    }

    /** What parsing does with a protocol no known kind has. */
    sealed interface UnrecognisedKinds {

        /** Refuses it, naming the accepted protocols. */
        data object Refuse : UnrecognisedKinds

        /** Keeps it as [Kind.Unrecognised]: only for reading another message's lineage, which a later version may have written. */
        @KeepsUnrecognisedTopicKinds
        data object Keep : UnrecognisedKinds
    }

    data class Namespace(val tenant: Name, val name: Name) {

        companion object {

            val default = Namespace(tenant = Name("public"), name = Name("default"))

            fun parse(namespace: String): Namespace = Topic.parse("${Kind.Persistent.protocol.value}://$namespace/some-topic").namespace
        }
    }

    companion object {

        internal const val SEPARATOR = '/'
        private const val EXPECTED_PARTS_COUNT = 5
        private const val PROTOCOL_GROUP = "([a-z][a-z0-9+.\\-]*)"
        private const val TENANT_GROUP = "([\\w.=:\\-]+)"
        private const val NAMESPACE_GROUP = "([\\w.=:\\-]+)"
        private const val NAME_GROUP = "([\\w.=:\\-]+)"
        private const val PATTERN = "$PROTOCOL_GROUP://$TENANT_GROUP/$NAMESPACE_GROUP/$NAME_GROUP"
        private val compiled by lazy { Pattern.compile(PATTERN) }

        /**
         * Parses a topic's full name, `<protocol>://<tenant>/<namespace>/<name>`. Refuses anything that doesn't match, a part containing `-:TOPIC:` or `-:ID:`, and a protocol no known kind has unless [unrecognisedKinds] keeps it.
         * Keeping it is only for reading another message's lineage: producing to or consuming from such a topic is refused.
         */
        @OptIn(KeepsUnrecognisedTopicKinds::class)
        fun parse(rawTopic: String, unrecognisedKinds: UnrecognisedKinds = UnrecognisedKinds.Refuse): Topic {

            require(rawTopic.count { it == SEPARATOR } < EXPECTED_PARTS_COUNT) { "Invalid topic. Maximum $EXPECTED_PARTS_COUNT parts are expected." }
            val matcher = compiled.matcher(rawTopic)
            if (!matcher.matches()) {
                error("Topic format '$rawTopic' does not match the expected pattern $PATTERN")
            }
            val protocol = matcher.group(1).let(::Name)
            val kind = when (unrecognisedKinds) {
                UnrecognisedKinds.Refuse -> Kind.withProtocol(protocol)
                UnrecognisedKinds.Keep -> Kind.known.firstOrNull { it.protocol == protocol } ?: Kind.Unrecognised.of(protocol)
            }
            val namespace = Namespace(tenant = matcher.group(2).let(::Name), name = matcher.group(3).let(::Name))
            val topicName = matcher.group(4).let(::Name)
            return of(kind, namespace, topicName)
        }

        /** The topic of the kind whose protocol is [protocol]. Refuses a protocol no known kind has, and a tenant, namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun of(protocol: Name, namespace: Namespace = Namespace.default, name: Name): Topic = of(Kind.withProtocol(protocol), namespace, name)

        /** Sequences no part of a topic's name may contain: the message ID format uses them as separators, so no reader of it ever has to guess where a topic ends. */
        internal val reservedSequences: Set<String> = setOf("-:TOPIC:", "-:ID:")

        /** The topic of [kind] in [namespace] named [name]. Refuses a tenant, namespace or name containing a sequence the message ID format reserves (`-:TOPIC:` or `-:ID:`), naming the sequence and the part. */
        fun of(kind: Kind, namespace: Namespace = Namespace.default, name: Name): Topic {

            requireNoReservedSequence(part = "tenant", value = namespace.tenant)
            requireNoReservedSequence(part = "namespace", value = namespace.name)
            requireNoReservedSequence(part = "name", value = name)
            return Topic(kind, namespace, name)
        }

        internal fun requireNoReservedSequence(part: String, value: Name) {

            val reserved = reservedSequences.firstOrNull { it in value.value } ?: return
            throw IllegalArgumentException("A topic's $part can't contain '$reserved', which the message ID format uses as a separator: '${value.value}'")
        }

        fun fullRawName(protocol: Name, namespace: Namespace, name: Name): Name = Name("${protocol.value}://${namespace.tenant.value}/${namespace.name.value}/${name.value}")

        /** The persistent topic [name] in [namespace]. Refuses a tenant, namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun persistent(name: Name, namespace: Namespace = Namespace.default): Topic = of(Kind.Persistent, namespace, name)

        /** The non-persistent topic [name] in [namespace]. Refuses a tenant, namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun nonPersistent(name: Name, namespace: Namespace = Namespace.default): Topic = of(Kind.NonPersistent, namespace, name)

        /** The scalable topic [name] in [namespace]. Refuses a tenant, namespace or name containing `-:TOPIC:` or `-:ID:`. */
        fun scalable(name: Name, namespace: Namespace = Namespace.default): Topic = of(Kind.Scalable, namespace, name)
    }

    /** A partition of a topic: the unit of order and of assignment within it, named by an [id] unique within its topic. Equal when the ids are. */
    class Partition private constructor(val id: Long) {

        override fun equals(other: Any?) = this === other || other is Partition && id == other.id

        override fun hashCode() = id.hashCode()

        override fun toString() = "Partition($id)"

        companion object {

            /** The partition with [id]. Refuses a negative id. */
            fun of(id: Long): Partition {

                require(id >= 0) { "A partition's id is never negative: $id" }
                return Partition(id)
            }
        }
    }
}
