package sollecitom.libs.swissknife.jwt.jose4j.processor

import sollecitom.libs.swissknife.jwt.domain.JWT
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import kotlin.time.Instant
import org.jose4j.jwt.JwtClaims
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.parse

internal class JoseJwtAdapter(private val delegate: JwtClaims) : JWT {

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