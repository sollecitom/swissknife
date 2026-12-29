package sollecitom.libs.swissknife.jwt.jose4j.examples

import assertk.assertThat
import assertk.assertions.containsOnly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.json.test.utils.containsSameEntriesAs
import sollecitom.libs.swissknife.jwt.domain.JwtContentEncryptionAlgorithm
import sollecitom.libs.swissknife.jwt.domain.MLDSA
import sollecitom.libs.swissknife.jwt.domain.MLDSA.Variant.ML_DSA_44
import sollecitom.libs.swissknife.jwt.domain.MLDSA.Variant.ML_DSA_65
import sollecitom.libs.swissknife.jwt.domain.MLDSA.Variant.ML_DSA_87
import sollecitom.libs.swissknife.jwt.domain.RSA
import sollecitom.libs.swissknife.jwt.domain.RSA.Variant.RSA_256
import sollecitom.libs.swissknife.jwt.domain.StringOrURI
import sollecitom.libs.swissknife.jwt.jose4j.issuer.newMLDSAJwtIssuer
import sollecitom.libs.swissknife.jwt.jose4j.issuer.newMLDSAKeyPair
import sollecitom.libs.swissknife.jwt.jose4j.issuer.newRSAJwtIssuer
import sollecitom.libs.swissknife.jwt.jose4j.processor.newAudienceSpecificJwtProcessor
import sollecitom.libs.swissknife.jwt.jose4j.processor.newJwtProcessor
import sollecitom.libs.swissknife.jwt.jose4j.processor.newJwtProcessorConfiguration
import sollecitom.libs.swissknife.jwt.jose4j.utils.expiryTime
import sollecitom.libs.swissknife.jwt.jose4j.utils.issuingTime
import sollecitom.libs.swissknife.jwt.jose4j.utils.notBeforeTime
import sollecitom.libs.swissknife.jwt.test.utils.jwtClaimsJson
import sollecitom.libs.swissknife.jwt.test.utils.newRandomRSAJwtIssuer
import sollecitom.libs.swissknife.jwt.test.utils.newKeyPair
import sollecitom.libs.swissknife.jwt.test.utils.newRSAJwtAudience
import sollecitom.libs.swissknife.jwt.test.utils.newRandomMLDSAJwtIssuer
import sollecitom.libs.swissknife.jwt.test.utils.newX25519JwtAudience
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import sollecitom.libs.swissknife.kotlin.extensions.time.truncatedToSeconds
import sollecitom.libs.swissknife.test.utils.assertions.containsSameElementsAs
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import org.jose4j.jwe.KeyManagementAlgorithmIdentifiers
import org.jose4j.jwk.OctetKeyPairJsonWebKey
import org.jose4j.jws.AlgorithmIdentifiers
import org.jose4j.jws.JsonWebSignature
import org.jose4j.jwt.JwtClaims
import org.jose4j.jwt.consumer.InvalidJwtException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class JwtExampleTests : Generators by Generators.testProvider {

    @Test
    fun `RSA JWT issuance and verification`() {

        val issuerKeyId = "issuer key"
        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = issuerKeyId)
        val audienceId = "audience".let(::StringOrURI)
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val jwtId = newId.ulid.monotonic().stringValue
        val subject = "subject"
        val issuingTime = now()
        val expiryTime = now() + 30.minutes
        val notBeforeTime = issuingTime - 5.seconds
        val rolesClaim = "roles"
        val roles = mutableListOf("role-1", "role-2")
        val claimsJson = jwtClaimsJson {
            it.jwtId = jwtId
            it.issuer = issuer.id.value
            it.setAudience(audienceId.value)
            it.subject = subject
            it.issuingTime = issuingTime
            it.expiryTime = expiryTime
            it.notBeforeTime = notBeforeTime
            it.setStringListClaim(rolesClaim, roles)
        }

        val issuedJwt = issuer.issueJwt(claimsJson)
        val processedJwt = processor.readAndVerify(issuedJwt, time = now())

        assertThat(processedJwt.id).isEqualTo(jwtId)
        assertThat(processedJwt.subject).isEqualTo(subject)
        assertThat(processedJwt.issuerId).isEqualTo(issuer.id)
        assertThat(processedJwt.audienceIds).containsOnly(audienceId)
        assertThat(processedJwt.issuedAt).isEqualTo(issuingTime.truncatedToSeconds())
        assertThat(processedJwt.expirationTime).isEqualTo(expiryTime.truncatedToSeconds())
        assertThat(processedJwt.notBeforeTime).isEqualTo(notBeforeTime.truncatedToSeconds())
        assertThat(processedJwt.getStringListClaimValue(rolesClaim)).containsSameElementsAs(roles)
        assertThat(processedJwt.claimsAsJson).containsSameEntriesAs(claimsJson)
    }

    @ParameterizedTest
    @MethodSource("mldsaVariants")
    fun `ML-DSA JWT issuance and verification`(variant: MLDSA.Variant) {

        val issuer = newRandomMLDSAJwtIssuer(variant = variant, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val subject = "subject"
        val issuedJwt = validClaims(issuer.id.value) { it.subject = subject }.let(issuer::issueJwt)

        val processedJwt = processor.readAndVerify(issuedJwt, time = now())

        assertThat(processedJwt.subject).isEqualTo(subject)
        assertThat(processedJwt.issuerId).isEqualTo(issuer.id)
    }

    @Test
    fun `an ML-DSA token signed with another key is rejected`() {

        val issuer = newRandomMLDSAJwtIssuer(variant = ML_DSA_65, keyId = "issuer key")
        val impostor = newRandomMLDSAJwtIssuer(variant = ML_DSA_65, keyId = "impostor key", id = issuer.id)
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val issuedJwt = validClaims(issuer.id.value).let(impostor::issueJwt)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `an ML-DSA token is rejected when the verification key uses another parameter set`() {

        val issuer = newRandomMLDSAJwtIssuer(variant = ML_DSA_44, keyId = "issuer key")
        val otherParameterSetIssuer = newRandomMLDSAJwtIssuer(variant = ML_DSA_65, keyId = "other key", id = issuer.id)
        val processor = newJwtProcessor(issuer.id, otherParameterSetIssuer.publicKey)
        val issuedJwt = validClaims(issuer.id.value).let(issuer::issueJwt)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `an ML-DSA issuer rejects keys of another parameter set`() {

        val keyPair = newMLDSAKeyPair(ML_DSA_44)

        assertThrows<IllegalArgumentException> { newMLDSAJwtIssuer(keyPair = keyPair, variant = ML_DSA_87, id = StringOrURI("issuer"), keyId = "issuer key") }
    }

    @Test
    fun `RSA-OAEP encrypted JWT issuance and verification`() {

        val issuerKeyId = "issuer key"
        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = issuerKeyId)
        val audienceKeyId = "audience key"
        val audience = newRSAJwtAudience(audienceKeyId)
        val processor = newAudienceSpecificJwtProcessor(audience, issuer.id, issuer.publicKey)
        val jwtId = newId.ulid.monotonic().stringValue
        val subject = "subject"
        val issuingTime = now()
        val expiryTime = now() + 30.minutes
        val notBeforeTime = issuingTime - 5.seconds
        val rolesClaim = "roles"
        val roles = mutableListOf("role-1", "role-2")
        val claimsJson = jwtClaimsJson {
            it.jwtId = jwtId
            it.issuer = issuer.id.value
            it.setAudience(audience.id.value)
            it.subject = subject
            it.issuingTime = issuingTime
            it.expiryTime = expiryTime
            it.notBeforeTime = notBeforeTime
            it.setStringListClaim(rolesClaim, roles)
        }

        val issuedEncryptedJwt = issuer.issueEncryptedJwt(claimsJson, audience, contentEncryptionAlgorithm = JwtContentEncryptionAlgorithm.AES_256_CBC_HMAC_SHA_512)
        val processedJwt = processor.readAndVerify(issuedEncryptedJwt, time = now())

        assertThat(processedJwt.id).isEqualTo(jwtId)
        assertThat(processedJwt.subject).isEqualTo(subject)
        assertThat(processedJwt.issuerId).isEqualTo(issuer.id)
        assertThat(processedJwt.audienceIds).containsOnly(audience.id)
        assertThat(processedJwt.issuedAt).isEqualTo(issuingTime.truncatedToSeconds())
        assertThat(processedJwt.expirationTime).isEqualTo(expiryTime.truncatedToSeconds())
        assertThat(processedJwt.notBeforeTime).isEqualTo(notBeforeTime.truncatedToSeconds())
        assertThat(processedJwt.getStringListClaimValue(rolesClaim)).containsSameElementsAs(roles)
        assertThat(processedJwt.claimsAsJson).containsSameEntriesAs(claimsJson)
    }

    @Test
    fun `an X25519 ECDH-ES encrypted token is rejected by default`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val audience = newX25519JwtAudience("audience key")
        val processor = newAudienceSpecificJwtProcessor(audience, issuer.id, issuer.publicKey)
        val issuedEncryptedJwt = issuer.issueEncryptedJwt(validClaims(issuer.id.value) { it.setAudience(audience.id.value) }, audience, contentEncryptionAlgorithm = JwtContentEncryptionAlgorithm.AES_256_CBC_HMAC_SHA_512)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedEncryptedJwt, time = now()) }
    }

    @Test
    fun `an X25519 ECDH-ES encrypted token is accepted when explicitly allowed`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val audience = newX25519JwtAudience("audience key")
        val processor = newAudienceSpecificJwtProcessor(audience, issuer.id, issuer.publicKey, acceptableEncryptionKeyEstablishmentAlgorithms = setOf(KeyManagementAlgorithmIdentifiers.ECDH_ES))
        val subject = "subject"
        val issuedEncryptedJwt = issuer.issueEncryptedJwt(validClaims(issuer.id.value) { it.setAudience(audience.id.value); it.subject = subject }, audience, contentEncryptionAlgorithm = JwtContentEncryptionAlgorithm.AES_256_CBC_HMAC_SHA_512)

        val processedJwt = processor.readAndVerify(issuedEncryptedJwt, time = now())

        assertThat(processedJwt.subject).isEqualTo(subject)
    }

    @Test
    fun `an EdDSA signed token is rejected by default`() {

        val issuerId = "issuer"
        val keyPair = newKeyPair(OctetKeyPairJsonWebKey.SUBTYPE_ED25519)
        val processor = newJwtProcessor(StringOrURI(issuerId), keyPair.public)
        val issuedJwt = JsonWebSignature().apply {
            payload = validClaims(issuerId).toString()
            key = keyPair.private
            algorithmHeaderValue = AlgorithmIdentifiers.EDDSA
        }.compactSerialization

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `an RSA issuer rejects keys smaller than the minimum size`() {

        val keyPair = KeyPairGenerator.getInstance(RSA.algorithmName).apply { initialize(2048) }.generateKeyPair()

        assertThrows<IllegalArgumentException> { newRSAJwtIssuer(keyPair = keyPair, variant = RSA_256, id = StringOrURI("issuer"), keyId = "issuer key") }
    }

    @Test
    fun `a token without issuer, subject, ID and issued-at time can be read without verifying`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val expiryTime = now() + 30.minutes
        val issuedJwt = issuer.issueJwt(jwtClaimsJson { it.expiryTime = expiryTime })

        val readJwt = processor.readWithoutVerifying(issuedJwt)

        assertThat(readJwt.expirationTime).isEqualTo(expiryTime.truncatedToSeconds())
        assertThat(readJwt.issuerId).isNull()
        assertThat(readJwt.subject).isNull()
        assertThat(readJwt.id).isNull()
        assertThat(readJwt.issuedAt).isNull()
        assertThat(readJwt.notBeforeTime).isNull()
    }

    @Test
    fun `a token without an issued-at time is accepted when the configuration does not require one`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey, newJwtProcessorConfiguration(requireIssuedAt = false))
        val subject = "subject"
        val issuedJwt = issuer.issueJwt(jwtClaimsJson {
            it.issuer = issuer.id.value
            it.subject = subject
            it.expiryTime = now() + 30.minutes
        })

        val processedJwt = processor.readAndVerify(issuedJwt, time = now())

        assertThat(processedJwt.subject).isEqualTo(subject)
        assertThat(processedJwt.issuerId).isEqualTo(issuer.id)
        assertThat(processedJwt.issuedAt).isNull()
    }

    @Test
    fun `an expired token is rejected`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val issuedJwt = validClaims(issuer.id.value) { it.expiryTime = now() - 5.minutes }.let(issuer::issueJwt)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `verifying a token at a time before it expires, though the system clock has passed its expiry`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val verificationTime = now() - 1.hours
        val issuedJwt = validClaims(issuer.id.value) {
            it.issuingTime = verificationTime - 1.minutes
            it.expiryTime = verificationTime + 30.minutes
        }.let(issuer::issueJwt)

        val processedJwt = processor.readAndVerify(issuedJwt, time = verificationTime)

        assertThat(processedJwt.issuerId).isEqualTo(issuer.id)
    }

    @Test
    fun `verifying a token at a time after it expires, though the system clock has not reached its expiry`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val issuedJwt = validClaims(issuer.id.value).let(issuer::issueJwt)

        val attempt = catchingFailures { processor.readAndVerify(issuedJwt, time = now() + 1.hours) }

        assertThat(attempt).failedThrowing<InvalidJwtException>()
    }

    @Test
    fun `verifying an audience-specific token at a time after it expires, though the system clock has not reached its expiry`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val audience = newRSAJwtAudience("audience key")
        val processor = newAudienceSpecificJwtProcessor(audience, issuer.id, issuer.publicKey)
        val claims = validClaims(issuer.id.value) { it.setAudience(audience.id.value) }
        val issuedEncryptedJwt = issuer.issueEncryptedJwt(claims, audience, contentEncryptionAlgorithm = JwtContentEncryptionAlgorithm.AES_256_CBC_HMAC_SHA_512)

        val attempt = catchingFailures { processor.readAndVerify(issuedEncryptedJwt, time = now() + 1.hours) }

        assertThat(attempt).failedThrowing<InvalidJwtException>()
    }

    @Test
    fun `a token signed with another key is rejected`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val impostor = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "impostor key", id = issuer.id)
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val issuedJwt = validClaims(issuer.id.value).let(impostor::issueJwt)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `a token from another issuer is rejected`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val issuedJwt = validClaims("another issuer").let(issuer::issueJwt)

        assertThrows<InvalidJwtException> { processor.readAndVerify(issuedJwt, time = now()) }
    }

    @Test
    fun `a token with a tampered payload is rejected`() {

        val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
        val processor = newJwtProcessor(issuer.id, issuer.publicKey)
        val (header, _, signature) = validClaims(issuer.id.value).let(issuer::issueJwt).split(".")
        val forgedPayload = validClaims(issuer.id.value) { it.subject = "admin" }.toString().toByteArray().let(Base64.getUrlEncoder().withoutPadding()::encodeToString)

        assertThrows<InvalidJwtException> { processor.readAndVerify("$header.$forgedPayload.$signature", time = now()) }
    }

    private fun mldsaVariants() = MLDSA.variants.toList()

    private fun validClaims(issuerId: String, customize: (JwtClaims) -> Unit = {}) = jwtClaimsJson {
        it.issuer = issuerId
        it.subject = "subject"
        it.issuingTime = now()
        it.expiryTime = now() + 30.minutes
        customize(it)
    }
}
