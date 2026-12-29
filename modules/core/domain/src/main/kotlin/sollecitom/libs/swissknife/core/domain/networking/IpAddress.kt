package sollecitom.libs.swissknife.core.domain.networking

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** An IP address, either [V4] or [V6]. Use [IpAddress.create] to parse from a string. */
sealed interface IpAddress {

    val value: InetAddress
    val stringValue: String get() = value.hostAddress

    @JvmInline
    value class V4(override val value: Inet4Address) : IpAddress {

        companion object {
            val localhost: V4 = create("127.0.0.1") as V4
        }
    }

    @JvmInline
    value class V6(override val value: Inet6Address) : IpAddress {

        companion object {
            val localhost: V6 = create("::1") as V6
        }
    }

    companion object {

        // The longest literal accepted: the longest IPv6 address text, in brackets, with an interface's scope id.
        private const val MAX_LITERAL_LENGTH = 64
        // Four decimal numbers without leading zeros: the one IPv4 form every parser reads as the same address.
        private val UNAMBIGUOUS_IPV4 = Regex("""(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){3}""")
        // At most four hex digits, as IPv6 groups are written; longer groups are padded with zeros that hide what they read as.
        private val IPV6_GROUP = Regex("[0-9a-fA-F]{0,4}")

        /**
         * Parses an IP address literal without looking up any host name. An IPv6 literal may be in brackets, as servers
         * report a client's address. Refuses an IPv4 literal in any form but four dotted decimal numbers, such as
         * `127.1`, `2130706433` or `0177.0.0.1`, which other parsers read as different addresses, and an IPv6 group
         * longer than four hex digits, such as `00001::1`.
         */
        fun create(rawIpAddress: String): IpAddress = when (val ipAddress = rawIpAddress.toInetAddress()) {
            is Inet4Address -> V4(ipAddress)
            else -> V6(ipAddress as Inet6Address)
        }

        private fun String.toInetAddress(): InetAddress {

            require(length <= MAX_LITERAL_LENGTH) { "an IP address literal has at most $MAX_LITERAL_LENGTH characters, and this text has $length" }
            require(hasUnambiguousParts()) { "$this is not an IP address literal in its unambiguous form" }
            return InetAddress.ofLiteral(this)
        }

        // Each IPv6 group has at most four hex digits, and the IPv4 part (the whole literal, or the dotted tail of an IPv6
        // literal such as ::ffff:1.2.3.4) is four decimal numbers.
        private fun String.hasUnambiguousParts(): Boolean {

            val address = removeSurrounding("[", "]").substringBefore('%')
            if (':' !in address) { return UNAMBIGUOUS_IPV4.matches(address) }
            val groups = address.split(':')
            val ipv4Part = groups.last().takeIf { '.' in it }
            val hexGroups = if (ipv4Part == null) groups else groups.dropLast(1)
            return hexGroups.all(IPV6_GROUP::matches) && (ipv4Part == null || UNAMBIGUOUS_IPV4.matches(ipv4Part))
        }
    }
}
