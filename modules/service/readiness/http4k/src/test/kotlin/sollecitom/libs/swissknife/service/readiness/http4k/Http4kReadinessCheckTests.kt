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
import sollecitom.libs.swissknife.readiness.domain.readinessProbes
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class Http4kReadinessCheckTests {

    @Test
    fun `checking a component that doesn't answer in time`() {

        val result = listOf(readinessAware { awaitCancellation() }).readinessProbes(timeout = SHORT_TIMEOUT).use { probes -> probes.http4kReadinessCheck()() }

        assertThat(result.pass).isFalse()
    }

    @Test
    fun `checking a component that's ready`() {

        val result = listOf(readinessAware { ReadinessCheckResult.Passed }).readinessProbes(timeout = LONG_ENOUGH).use { probes -> probes.http4kReadinessCheck()() }

        assertThat(result.pass).isTrue()
    }

    @Test
    fun `checking several components at once, each of them ready or not`() {

        val components = setOf(readinessAware(Name("database")) { ReadinessCheckResult.Passed }, readinessAware(Name("broker")) { ReadinessCheckResult.Failed("unreachable") })
        val result = components.readinessProbes(timeout = LONG_ENOUGH).use { probes -> probes.http4kReadinessCheck()() }

        val passByName = result.associate { part -> part.name to part.pass }
        assertThat(passByName).isEqualTo(mapOf("database" to true, "broker" to false))
    }

    @Test
    fun `checking several components at once, none of which answers`() {

        val components = (1..CONCURRENT_CHECKS).map { index -> readinessAware(Name("component $index")) { awaitCancellation() } }
        val (result, took) = components.readinessProbes(timeout = SHORT_TIMEOUT).use { probes -> measureTimedValue { probes.http4kReadinessCheck()() } }

        assertThat(result.pass).isFalse()
        assertThat(took).isLessThan(SHORT_TIMEOUT * CONCURRENT_CHECKS)
    }

    @Test
    fun `checking at once a healthy component and one whose check throws`() {

        val components = setOf(readinessAware(Name("database")) { ReadinessCheckResult.Passed }, readinessAware(Name("broker")) { throw IllegalStateException("broken client") })
        val result = components.readinessProbes(timeout = LONG_ENOUGH).use { probes -> probes.http4kReadinessCheck()() }

        val passByName = result.associate { part -> part.name to part.pass }
        assertThat(passByName).isEqualTo(mapOf("database" to true, "broker" to false))
    }

    @Test
    fun `checking at once a healthy component and one whose check blocks its thread`() {

        val blocking = readinessAware(Name("broker")) {
            Thread.sleep(BLOCKING.inWholeMilliseconds)
            ReadinessCheckResult.Passed
        }
        val components = setOf(readinessAware(Name("database")) { ReadinessCheckResult.Passed }, blocking)
        val (result, took) = components.readinessProbes(timeout = SHORT_TIMEOUT).use { probes -> measureTimedValue { probes.http4kReadinessCheck()() } }

        val passByName = result.associate { part -> part.name to part.pass }
        assertThat(passByName).isEqualTo(mapOf("database" to true, "broker" to false))
        assertThat(took).isLessThan(BLOCKING)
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

        // How long a blocking check holds its thread: far longer than the short timeout, so only the timeout can end the check in time.
        val BLOCKING = 3.seconds

        // Enough checks that running them one after another would take far longer than one timeout.
        const val CONCURRENT_CHECKS = 4
    }
}
