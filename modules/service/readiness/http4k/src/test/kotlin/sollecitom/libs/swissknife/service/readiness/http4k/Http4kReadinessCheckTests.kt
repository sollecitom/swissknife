package sollecitom.libs.swissknife.service.readiness.http4k

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineScope
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class Http4kReadinessCheckTests {

    @Test
    fun `a check that does not answer in time reports not ready`() {

        val check = readinessAware { awaitCancellation() }.http4kReadinessCheckWithModuleName(Name("module"), timeout = 100.milliseconds)

        val result = check()

        assertThat(result.pass).isFalse()
    }

    @Test
    fun `a passing check reports ready`() {

        val check = readinessAware { ReadinessCheckResult.Passed }.http4kReadinessCheck

        val result = check()

        assertThat(result.pass).isTrue()
    }

    @Test
    fun `several components' checks that don't answer in time report not ready`() {

        val components = setOf(readinessAware(Name("database")) { awaitCancellation() }, readinessAware(Name("broker")) { awaitCancellation() })

        val passes = components.http4kReadinessChecks(timeout = 100.milliseconds).map { check -> check().pass }

        assertThat(passes).isEqualTo(listOf(false, false))
    }

    @Test
    fun `turning several components into checks`() {

        val components = setOf(readinessAware(Name("database")) { ReadinessCheckResult.Passed }, readinessAware(Name("broker")) { ReadinessCheckResult.Failed("unreachable") })

        val passByName = components.http4kReadinessChecks(timeout = LONG_ENOUGH).associate { check -> check.name to check().pass }

        assertThat(passByName).isEqualTo(mapOf("database" to true, "broker" to false))
    }

    private fun readinessAware(name: Name = Name("check"), check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = name
        override val readinessCheck = check
    }

    private companion object {
        // Longer than any of these checks takes to answer, so only their own results decide.
        val LONG_ENOUGH = 5.seconds
    }
}
