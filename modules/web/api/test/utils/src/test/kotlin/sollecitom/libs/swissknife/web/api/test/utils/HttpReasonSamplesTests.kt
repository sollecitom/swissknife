package sollecitom.libs.swissknife.web.api.test.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.types.sealedLeaves
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.http.HttpReason

@TestInstance(PER_CLASS)
class HttpReasonSamplesTests {

    @Test
    fun `every reason swissknife declares has a sample`() {

        val reasons = HttpReason::class.java.sealedLeaves
        val sampled: Set<Class<*>> = HttpReason.samples.map { it.javaClass }.toSet()

        assertThat(reasons).isNotEmpty()
        assertThat(sampled).isEqualTo(reasons)
    }

    @Test
    fun `every reason swissknife declares has the effect of its code`() {

        HttpReason.samples.forEach { sample -> assertThat(sample as HttpFailure).hasTheEffectOfItsCode() }
    }
}
