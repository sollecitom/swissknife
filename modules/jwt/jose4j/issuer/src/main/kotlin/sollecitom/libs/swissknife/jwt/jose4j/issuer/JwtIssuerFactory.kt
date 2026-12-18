package sollecitom.libs.swissknife.jwt.jose4j.issuer

import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.jwt.domain.JwtIssuer
import sollecitom.libs.swissknife.jwt.domain.MLDSA
import sollecitom.libs.swissknife.jwt.domain.RSA
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import sollecitom.libs.swissknife.kotlin.extensions.text.string
import org.jose4j.jwk.OkpJwkGenerator
import org.jose4j.jwk.RsaJwkGenerator
import sollecitom.libs.swissknife.core.utils.string
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.NamedParameterSpec

fun newRSAJwtIssuer(keyPair: KeyPair, variant: RSA.Variant, id: StringOrURI, keyId: String): JwtIssuer = RSAJoseIssuerAdapter(keyPair, keyId, id, variant)

context(randomGenerator: RandomGenerator)
fun newRSAJwtIssuer(variant: RSA.Variant, keyId: String, id: StringOrURI): JwtIssuer {

    val keyPair = newRSAKeyPair(keyId)
    return newRSAJwtIssuer(keyPair = keyPair, variant = variant, id = id, keyId = keyId)
}

fun newMLDSAJwtIssuer(keyPair: KeyPair, variant: MLDSA.Variant, id: StringOrURI, keyId: String): JwtIssuer = MLDSAJoseIssuerAdapter(keyPair, keyId, id, variant)

context(randomGenerator: RandomGenerator)
fun newMLDSAJwtIssuer(variant: MLDSA.Variant, keyId: String, id: StringOrURI): JwtIssuer = newMLDSAJwtIssuer(keyPair = newMLDSAKeyPair(variant), variant = variant, id = id, keyId = keyId)

context(randomGenerator: RandomGenerator)
fun newMLDSAKeyPair(variant: MLDSA.Variant): KeyPair = KeyPairGenerator.getInstance(MLDSA.algorithmName).apply { initialize(NamedParameterSpec(variant.name), randomGenerator.secureRandom) }.generateKeyPair()

context(randomGenerator: RandomGenerator)
fun newRSAKeyPair(keyId: String = randomGenerator.string(wordLength = 20)): KeyPair {

    val rsaJsonWebKey = RsaJwkGenerator.generateJwk(RSA.minimumKeySizeInBits, null, randomGenerator.secureRandom)
    rsaJsonWebKey.keyId = keyId
    return KeyPair(rsaJsonWebKey.getRsaPublicKey(), rsaJsonWebKey.rsaPrivateKey)
}

context(randomGenerator: RandomGenerator)
fun newKeyPair(keyType: String): KeyPair {

    val jwk = OkpJwkGenerator.generateJwk(keyType, null, randomGenerator.secureRandom)
    return KeyPair(jwk.publicKey, jwk.privateKey)
}
