package sollecitom.libs.swissknife.jwt.jose4j.processor

import sollecitom.libs.swissknife.jwt.domain.JWT
import sollecitom.libs.swissknife.jwt.domain.JwtProcessor
import org.jose4j.jwt.JwtClaims
import org.jose4j.jwt.NumericDate
import org.jose4j.jwt.consumer.JwtConsumerBuilder
import kotlin.time.Instant

/**
 * A [JwtProcessor] verifying with consumers [configure] sets up. jose4j fixes a consumer's evaluation time when it is
 * built, so each verification configures a builder of its own and builds a consumer at the time it is given.
 */
class JoseJwtProcessor(private val configure: JwtConsumerBuilder.() -> Unit) : JwtProcessor {

    private val noChecksConsumer = JwtConsumerBuilder().setSkipAllValidators().setDisableRequireSignature().setSkipSignatureVerification().build()

    override fun readAndVerify(jwt: String, time: Instant) = JwtConsumerBuilder().apply(configure).setEvaluationTime(time.toNumericDate()).build().processToClaims(jwt).toJwt()

    override fun readWithoutVerifying(jwt: String) = noChecksConsumer.processToClaims(jwt).toJwt()

    private fun JwtClaims.toJwt(): JWT = JoseJwtAdapter(this)

    private fun Instant.toNumericDate(): NumericDate = NumericDate.fromMilliseconds(toEpochMilliseconds())
}
