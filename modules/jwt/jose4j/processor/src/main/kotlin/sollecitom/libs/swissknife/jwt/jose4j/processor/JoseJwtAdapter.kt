package sollecitom.libs.swissknife.jwt.jose4j.processor

import sollecitom.libs.swissknife.jwt.domain.JWT
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import kotlin.time.Instant
import org.jose4j.jwt.JwtClaims
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.json.parsing.parse

/**
 * A JWT read from jose4j's claims. jose4j reads a token's claims before it checks the signature, but without recursing; turning the claims into JSON here recurses with their nesting,
 * and `readWithoutVerifying` does it for claims nobody vouched for. So claims nested deeper than JSON parsing allows ([JsonParsing.MAX_NESTING_DEPTH]) are refused, measured without recursion, before that.
 */
internal class JoseJwtAdapter(private val delegate: JwtClaims) : JWT {

    init {
        require(delegate.claimsMap.isNestedWithin(JsonParsing.MAX_NESTING_DEPTH)) { "The token's claims are nested deeper than ${JsonParsing.MAX_NESTING_DEPTH}" }
    }

    override val id: String? = delegate.jwtId
    override val subject: String? = delegate.subject
    override val claimsAsJson = JSONObject.parse(delegate.toJson())
    override val issuerId: StringOrURI? = delegate.issuer?.let(::StringOrURI)
    override val audienceIds = delegate.audience.map(::StringOrURI)
    override val issuedAt: Instant? = delegate.issuedAt?.let { Instant.fromEpochMilliseconds(it.valueInMillis) }
    override val expirationTime: Instant? = delegate.expirationTime?.let { Instant.fromEpochMilliseconds(it.valueInMillis) }
    override val notBeforeTime: Instant? = delegate.notBefore?.let { Instant.fromEpochMilliseconds(it.valueInMillis) }

    override fun hasClaim(name: String): Boolean = delegate.hasClaim(name)

    override fun getStringListClaimValue(name: String): List<String> = delegate.getStringListClaimValue(name)
    override fun getStringClaimValue(name: String): String = delegate.getStringClaimValue(name)
}

private fun Map<*, *>.isNestedWithin(maximumDepth: Int): Boolean {

    val pending = ArrayDeque<Pair<Any?, Int>>().apply { addLast(this@isNestedWithin to 1) }
    while (pending.isNotEmpty()) {
        val (value, depth) = pending.removeLast()
        val children = when (value) {
            is Map<*, *> -> value.values
            is Collection<*> -> value
            else -> continue
        }
        if (depth > maximumDepth) return false
        children.forEach { child -> pending.addLast(child to depth + 1) }
    }
    return true
}
