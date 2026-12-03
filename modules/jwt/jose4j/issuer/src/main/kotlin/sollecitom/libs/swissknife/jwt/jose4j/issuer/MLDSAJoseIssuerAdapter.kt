package sollecitom.libs.swissknife.jwt.jose4j.issuer

import sollecitom.libs.swissknife.jwt.domain.JwtAudience
import sollecitom.libs.swissknife.jwt.domain.JwtContentEncryptionAlgorithm
import sollecitom.libs.swissknife.jwt.domain.JwtIssuer
import sollecitom.libs.swissknife.jwt.domain.MLDSA
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import sollecitom.libs.swissknife.jwt.jose4j.utils.ensureMLDSAJoseAlgorithmsAreRegistered
import sollecitom.libs.swissknife.jwt.jose4j.utils.mldsaParameterSet
import org.jose4j.jws.JsonWebSignature
import org.json.JSONObject
import java.security.KeyPair
import java.security.PublicKey

class MLDSAJoseIssuerAdapter(private val keyPair: KeyPair, private val keyId: String, override val id: StringOrURI, private val variant: MLDSA.Variant) : JwtIssuer {

    init {
        require(keyPair.public.mldsaParameterSet == variant.name) { "Public key parameter set '${keyPair.public.mldsaParameterSet}' must be ${variant.name}." }
        require(keyPair.private.mldsaParameterSet == variant.name) { "Private key parameter set '${keyPair.private.mldsaParameterSet}' must be ${variant.name}." }
        ensureMLDSAJoseAlgorithmsAreRegistered()
    }

    override val publicKey: PublicKey get() = keyPair.public

    override fun issueJwt(claims: JSONObject): String {

        val jws = JsonWebSignature()
        jws.payload = claims.toString()
        jws.key = keyPair.private
        jws.keyIdHeaderValue = keyId
        jws.algorithmHeaderValue = variant.name
        return jws.compactSerialization
    }

    override fun encryptJwt(innerJwt: String, audience: JwtAudience, contentEncryptionAlgorithm: JwtContentEncryptionAlgorithm) = encryptedJwt(innerJwt = innerJwt, audience = audience, contentEncryptionAlgorithm = contentEncryptionAlgorithm)
}
