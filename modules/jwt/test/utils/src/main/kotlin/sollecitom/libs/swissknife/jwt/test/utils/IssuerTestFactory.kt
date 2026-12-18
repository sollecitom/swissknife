package sollecitom.libs.swissknife.jwt.test.utils

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.text.random
import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.core.utils.string
import sollecitom.libs.swissknife.jwt.domain.MLDSA
import sollecitom.libs.swissknife.jwt.domain.RSA
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import sollecitom.libs.swissknife.jwt.jose4j.issuer.newMLDSAJwtIssuer
import sollecitom.libs.swissknife.jwt.jose4j.issuer.newRSAJwtIssuer
import sollecitom.libs.swissknife.kotlin.extensions.text.string
import java.net.URI

context(randomGenerator: RandomGenerator)
fun newRandomRSAJwtIssuer(variant: RSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: StringOrURI) = newRSAJwtIssuer(variant = variant, keyId = keyId, id = id)

context(randomGenerator: RandomGenerator)
fun newRandomRSAJwtIssuer(variant: RSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: String = Name.random().value) = newRSAJwtIssuer(variant = variant, keyId = keyId, id = StringOrURI(id))

context(randomGenerator: RandomGenerator)
fun newRandomRSAJwtIssuer(variant: RSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: URI) = newRSAJwtIssuer(variant = variant, keyId = keyId, id = StringOrURI(id))

context(randomGenerator: RandomGenerator)
fun newRandomMLDSAJwtIssuer(variant: MLDSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: StringOrURI) = newMLDSAJwtIssuer(variant = variant, keyId = keyId, id = id)

context(randomGenerator: RandomGenerator)
fun newRandomMLDSAJwtIssuer(variant: MLDSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: String = Name.random().value) = newMLDSAJwtIssuer(variant = variant, keyId = keyId, id = StringOrURI(id))

context(randomGenerator: RandomGenerator)
fun newRandomMLDSAJwtIssuer(variant: MLDSA.Variant, keyId: String = randomGenerator.string(wordLength = 6), id: URI) = newMLDSAJwtIssuer(variant = variant, keyId = keyId, id = StringOrURI(id))
