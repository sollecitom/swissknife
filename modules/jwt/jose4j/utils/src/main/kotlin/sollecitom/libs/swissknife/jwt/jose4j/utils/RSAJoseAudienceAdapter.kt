package sollecitom.libs.swissknife.jwt.jose4j.utils

import sollecitom.libs.swissknife.jwt.domain.JwtAudience
import sollecitom.libs.swissknife.jwt.domain.RSA
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import java.security.KeyPair
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.RSAPublicKey

class RSAJoseAudienceAdapter(private val keyPair: KeyPair, override val keyId: String, override val id: StringOrURI) : JwtAudience {

    init {
        require(keyPair.public.algorithm == RSA.algorithmName) { "Public key must use ${RSA.algorithmName}" }
        require(keyPair.private.algorithm == RSA.algorithmName) { "Private key must use ${RSA.algorithmName}" }
        require((keyPair.public as RSAPublicKey).modulus.bitLength() >= RSA.minimumKeySizeInBits) { "RSA keys must be at least ${RSA.minimumKeySizeInBits} bits" }
    }

    override val publicKey: PublicKey get() = keyPair.public
    override val privateKey: PrivateKey get() = keyPair.private
}
