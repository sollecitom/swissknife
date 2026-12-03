package sollecitom.libs.swissknife.jwt.jose4j.utils

import sollecitom.libs.swissknife.jwt.domain.MLDSA
import org.jose4j.jwa.AlgorithmFactoryFactory
import org.jose4j.jws.BaseSignatureAlgorithm
import org.jose4j.lang.InvalidKeyException
import java.security.AsymmetricKey
import java.security.Key
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.NamedParameterSpec

class MLDSAJoseSignatureAlgorithm(private val variant: MLDSA.Variant) : BaseSignatureAlgorithm(variant.name, variant.name, MLDSA.keyType) {

    override fun validatePrivateKey(privateKey: PrivateKey) = validate(privateKey)

    override fun validatePublicKey(publicKey: PublicKey) = validate(publicKey)

    private fun validate(key: Key) {
        if (key.mldsaParameterSet != variant.name) throw InvalidKeyException("Key with parameter set '${key.mldsaParameterSet}' cannot be used with ${variant.name}")
    }
}

val Key.mldsaParameterSet: String get() = ((this as? AsymmetricKey)?.params as? NamedParameterSpec)?.name ?: algorithm

fun ensureMLDSAJoseAlgorithmsAreRegistered() = mldsaJoseAlgorithmsRegistration

private val mldsaJoseAlgorithmsRegistration: Unit by lazy {
    val factory = AlgorithmFactoryFactory.getInstance().jwsAlgorithmFactory
    MLDSA.variants.map(::MLDSAJoseSignatureAlgorithm).forEach(factory::registerAlgorithm)
}
