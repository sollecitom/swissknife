package sollecitom.libs.swissknife.jwt.jose4j.issuer

import sollecitom.libs.swissknife.jwt.domain.JwtAudience
import sollecitom.libs.swissknife.jwt.domain.JwtContentEncryptionAlgorithm
import sollecitom.libs.swissknife.jwt.domain.RSA
import org.jose4j.jwe.JsonWebEncryption
import org.jose4j.jwe.KeyManagementAlgorithmIdentifiers
import java.security.PublicKey

internal fun encryptedJwt(innerJwt: String, audience: JwtAudience, contentEncryptionAlgorithm: JwtContentEncryptionAlgorithm): String {

    val jwe = JsonWebEncryption()
    jwe.algorithmHeaderValue = audience.publicKey.keyManagementAlgorithm
    jwe.encryptionMethodHeaderParameter = contentEncryptionAlgorithm.value
    jwe.key = audience.publicKey
    jwe.keyIdHeaderValue = audience.keyId
    jwe.contentTypeHeaderValue = OUTER_JWT_CONTENT_TYPE_HEADER_VALUE
    jwe.payload = innerJwt
    return jwe.compactSerialization
}

private val PublicKey.keyManagementAlgorithm: String
    get() = when (algorithm) {
        RSA.algorithmName -> KeyManagementAlgorithmIdentifiers.RSA_OAEP_256
        else -> KeyManagementAlgorithmIdentifiers.ECDH_ES
    }

private const val OUTER_JWT_CONTENT_TYPE_HEADER_VALUE = "JWT"
