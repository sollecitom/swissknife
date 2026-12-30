package sollecitom.libs.swissknife.jwt.jose4j.examples

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.json.JSONArray
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.jwt.domain.RSA.Variant.RSA_256
import sollecitom.libs.swissknife.jwt.jose4j.processor.newJwtProcessor
import sollecitom.libs.swissknife.jwt.jose4j.utils.expiryTime
import sollecitom.libs.swissknife.jwt.jose4j.utils.issuingTime
import sollecitom.libs.swissknife.jwt.test.utils.jwtClaimsJson
import sollecitom.libs.swissknife.jwt.test.utils.newRandomRSAJwtIssuer
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.onAVirtualThread
import kotlin.time.Duration.Companion.minutes

// jose4j reads a token's claims before it checks the signature, so a token's nesting is its sender's to choose: the deepest an 8 KiB header can carry is refused on a request thread, whoever signed it.
@TestInstance(PER_CLASS)
class NestedClaimsTests : Generators by Generators.testProvider {

    private val issuer = newRandomRSAJwtIssuer(variant = RSA_256, keyId = "issuer key")
    private val processor = newJwtProcessor(issuer.id, issuer.publicKey)

    @Test
    fun `reading without verifying a token whose claims nest as deeply as a request's headers allow`() {

        val token = tokenWithClaimsNested(depth = DEEPEST_IN_A_HEADER)

        val attempt = onAVirtualThread { catchingFailures { processor.readWithoutVerifying(token) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `verifying a token whose claims nest as deeply as a request's headers allow`() {

        val token = tokenWithClaimsNested(depth = DEEPEST_IN_A_HEADER)

        val attempt = onAVirtualThread { catchingFailures { processor.readAndVerify(token, time = now()) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `verifying a token whose claims nest as deeply as JSON parsing allows`() {

        val token = tokenWithClaimsNested(depth = JsonParsing.MAX_NESTING_DEPTH)

        val jwt = onAVirtualThread { processor.readAndVerify(token, time = now()) }

        assertThat(jwt.issuerId).isEqualTo(issuer.id)
    }

    // The claims object counts as the first level, and an array holds each further one: arrays nest most deeply in the fewest characters.
    private fun tokenWithClaimsNested(depth: Int): String {

        val nested = (3..depth).fold(JSONArray()) { inner, _ -> JSONArray().put(inner) }
        val claims = jwtClaimsJson {
            it.issuer = issuer.id.value
            it.subject = "subject"
            it.issuingTime = now()
            it.expiryTime = now() + 30.minutes
        }.put("nested", nested)
        return issuer.issueJwt(claims)
    }

    private companion object {
        // About as deep as claims can nest in a token that fits Jetty's default 8 KiB of request headers, base64url-encoded and signed.
        const val DEEPEST_IN_A_HEADER = 2_500
    }
}
