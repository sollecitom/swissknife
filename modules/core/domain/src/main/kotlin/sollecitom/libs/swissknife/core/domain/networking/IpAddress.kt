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

        // Four decimal numbers without leading zeros: the one IPv4 form every parser reads as the same address.
        private val UNAMBIGUOUS_IPV4 = Regex("""(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){3}""")

        /**
         * Parses an IP address literal without looking up any host name. An IPv6 literal may be in brackets, as servers
         * report a client's address. Refuses an IPv4 literal in any form but four dotted decimal numbers, such as
         * `127.1`, `2130706433` or `0177.0.0.1`, which other parsers read as different addresses.
         */
        fun create(rawIpAddress: String): IpAddress = when (val ipAddress = rawIpAddress.toInetAddress()) {
            is Inet4Address -> V4(ipAddress)
            else -> V6(ipAddress as Inet6Address)
        }

        private fun String.toInetAddress(): InetAddress {

            require(hasUnambiguousIpv4Part()) { "$this is not an IP address literal in its unambiguous form" }
            return InetAddress.ofLiteral(this)
        }

        // The IPv4 part is the whole literal, or the dotted tail of an IPv6 literal such as ::ffff:1.2.3.4.
        private fun String.hasUnambiguousIpv4Part(): Boolean {

            val address = substringBefore('%').removeSurrounding("[", "]")
            val ipv4Part = address.substringAfterLast(':')
            return (':' in address && '.' !in ipv4Part) || UNAMBIGUOUS_IPV4.matches(ipv4Part)
        }
    }
}
