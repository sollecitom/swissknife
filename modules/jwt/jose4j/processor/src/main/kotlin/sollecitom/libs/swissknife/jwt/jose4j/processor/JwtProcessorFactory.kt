package sollecitom.libs.swissknife.jwt.jose4j.processor

import sollecitom.libs.swissknife.jwt.domain.*
import sollecitom.libs.swissknife.jwt.jose4j.utils.ensureMLDSAJoseAlgorithmsAreRegistered
import org.jose4j.jwa.AlgorithmConstraints
import org.jose4j.jwt.consumer.JwtConsumerBuilder
import java.security.PublicKey

fun newJwtProcessor(issuerId: StringOrURI, issuerPublicKey: PublicKey, configuration: JwtProcessor.Configuration = newJwtProcessorConfiguration()): JwtProcessor = newJwtProcessor(JwtParty.invoke(issuerId, issuerPublicKey), configuration)

fun newJwtProcessor(issuer: JwtParty, configuration: JwtProcessor.Configuration = newJwtProcessorConfiguration()): JwtProcessor {

    ensureMLDSAJoseAlgorithmsAreRegistered()
    return JoseJwtProcessor { verifying(issuer, configuration) }
}

private fun JwtConsumerBuilder.verifying(issuer: JwtParty, configuration: JwtProcessor.Configuration) {

    setExpectedIssuer(issuer.id.value)
    setSkipDefaultAudienceValidation()
    setVerificationKey(issuer.publicKey)
    if (configuration.requireSubject) {
        setRequireSubject()
    }
    if (configuration.requireIssuedAt) {
        setRequireIssuedAt()
    }
    if (configuration.requireExpirationTime) {
        setRequireExpirationTime()
    }
    configuration.maximumFutureValidityInMinutes?.let(this::setMaxFutureValidityInMinutes)
    setJwsAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, *configuration.acceptableSignatureAlgorithms.toTypedArray())
}

fun newAudienceSpecificJwtProcessor(audience: JwtAudience, issuerId: StringOrURI, issuerPublicKey: PublicKey, configuration: JwtProcessor.Configuration = newJwtProcessorConfiguration()): JwtProcessor {

    ensureMLDSAJoseAlgorithmsAreRegistered()
    return JoseJwtProcessor { verifyingFor(audience, issuerId, issuerPublicKey, configuration) }
}

private fun JwtConsumerBuilder.verifyingFor(audience: JwtAudience, issuerId: StringOrURI, issuerPublicKey: PublicKey, configuration: JwtProcessor.Configuration) {

    setExpectedIssuer(issuerId.value)
    setVerificationKey(issuerPublicKey)
    setExpectedAudience(audience.id.value)
    setDecryptionKey(audience.privateKey)
    if (configuration.requireSubject) {
        setRequireSubject()
    }
    if (configuration.requireIssuedAt) {
        setRequireIssuedAt()
    }
    if (configuration.requireExpirationTime) {
        setRequireExpirationTime()
    }
    configuration.maximumFutureValidityInMinutes?.let(this::setMaxFutureValidityInMinutes)
    setJwsAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, *configuration.acceptableSignatureAlgorithms.toTypedArray())
    setJweAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, *configuration.acceptableEncryptionKeyEstablishmentAlgorithms.toTypedArray())
    setJweContentEncryptionAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, *configuration.acceptableContentEncryptionAlgorithms.map { it.value }.toTypedArray())
}

fun newAudienceSpecificJwtProcessor(audience: JwtAudience, issuerId: StringOrURI, issuerPublicKey: PublicKey, acceptableSignatureAlgorithms: Set<String> = newJwtProcessorConfiguration().acceptableSignatureAlgorithms, acceptableEncryptionKeyEstablishmentAlgorithms: Set<String> = newJwtProcessorConfiguration().acceptableEncryptionKeyEstablishmentAlgorithms, acceptableContentEncryptionAlgorithms: Set<JwtContentEncryptionAlgorithm> = newJwtProcessorConfiguration().acceptableContentEncryptionAlgorithms): JwtProcessor = newAudienceSpecificJwtProcessor(audience, issuerId, issuerPublicKey, newJwtProcessorConfiguration(acceptableSignatureAlgorithms = acceptableSignatureAlgorithms, acceptableEncryptionKeyEstablishmentAlgorithms = acceptableEncryptionKeyEstablishmentAlgorithms, acceptableContentEncryptionAlgorithms = acceptableContentEncryptionAlgorithms))