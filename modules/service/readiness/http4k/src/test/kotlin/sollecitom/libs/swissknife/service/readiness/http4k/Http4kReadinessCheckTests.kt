package sollecitom.libs.swissknife.service.readiness.http4k

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isLessThan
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
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class Http4kReadinessCheckTests {

    @Test
    fun `checking a module's component that doesn't answer in time`() {

        val check = readinessAware { awaitCancellation() }.http4kReadinessCheckWithModuleName(Name("module"), timeout = SHORT_TIMEOUT)

        val result = check()

        assertThat(result.pass).isFalse()
    }

    @Test
    fun `checking a component that's ready`() {

        val check = readinessAware { ReadinessCheckResult.Passed }.http4kReadinessCheck(timeout = LONG_ENOUGH)

        val result = check()

        assertThat(result.pass).isTrue()
    }

    @Test
    fun `checking several components at once, each of them ready or not`() {

        val components = setOf(readinessAware(Name("database")) { ReadinessCheckResult.Passed }, readinessAware(Name("broker")) { ReadinessCheckResult.Failed("unreachable") })
        val check = components.http4kReadinessCheckOfAll(timeout = LONG_ENOUGH)

        val result = check()

        val passByName = result.associate { part -> part.name to part.pass }
        assertThat(passByName).isEqualTo(mapOf("database" to true, "broker" to false))
    }

    @Test
    fun `checking several components at once, none of which answers`() {

        val components = (1..CONCURRENT_CHECKS).map { index -> readinessAware(Name("component $index")) { awaitCancellation() } }
        val check = components.http4kReadinessCheckOfAll(timeout = SHORT_TIMEOUT)

        val (result, took) = measureTimedValue { check() }

        assertThat(result.pass).isFalse()
        assertThat(took).isLessThan(SHORT_TIMEOUT * CONCURRENT_CHECKS)
    }

    private fun readinessAware(name: Name = Name("check"), check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = name
        override val readinessCheck = check
    }

    private companion object {
        // Longer than any of these checks takes to answer, so only their own results decide.
        val LONG_ENOUGH = 5.seconds

        // How long a check that never answers runs before it counts as failed: short, so the tests are quick.
        val SHORT_TIMEOUT = 500.milliseconds

        // Enough checks that running them one after another would take far longer than one timeout.
        const val CONCURRENT_CHECKS = 4
    }
}
