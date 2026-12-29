package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.prop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@TestInstance(PER_CLASS)
class StartupReadinessTests {

    @Test
    fun `reading the startup readiness timeout from an environment that doesn't set it`() {

        val timeout = EnvironmentKey.startupReadinessTimeout(Environment.EMPTY)

        assertThat(timeout).isEqualTo(defaultStartupReadinessTimeout)
    }

    @Test
    fun `reading the startup readiness timeout from an environment that sets it`() {

        val environment = Environment.from("STARTUP_READINESS_TIMEOUT" to "2m")

        val timeout = EnvironmentKey.startupReadinessTimeout(environment)

        assertThat(timeout).isEqualTo(2.minutes)
    }

    @Test
    fun `checking startup readiness of a driven adapter that never answers`() = test {

        val environment = Environment.from(EnvironmentKey.startupReadinessTimeout.name to CONFIGURED_TIMEOUT.toString())
        val adapters = setOf(readinessAware { awaitCancellation() })

        val result = adapters.checkStartupReadiness(environment)

        assertThat(result).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains(CONFIGURED_TIMEOUT.toString())
    }

    @Test
    fun `attempting to check startup readiness with a timeout of zero`() = test {

        val environment = Environment.from(EnvironmentKey.startupReadinessTimeout.name to "0s")
        val adapters = setOf(readinessAware { ReadinessCheckResult.Passed })

        val attempt = suspendCatchingFailures { adapters.checkStartupReadiness(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "startup.readiness.timeout", value = "0s", accepts = ACCEPTED_TIMEOUTS))
    }

    @Test
    fun `attempting to check startup readiness with an unbounded timeout`() = test {

        val environment = Environment.from(EnvironmentKey.startupReadinessTimeout.name to UNBOUNDED)
        val adapters = setOf(readinessAware { ReadinessCheckResult.Passed })

        val attempt = suspendCatchingFailures { adapters.checkStartupReadiness(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "startup.readiness.timeout", value = UNBOUNDED, accepts = ACCEPTED_TIMEOUTS))
    }

    private fun readinessAware(check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = Name("dependency")
        override val readinessCheck = check
    }

    private companion object {
        // Far shorter than the default and than the test's own timeout, so only the configured bound can end the check.
        val CONFIGURED_TIMEOUT = 300.milliseconds

        // A duration that never ends, as the environment writes it.
        const val UNBOUNDED = "Infinity"

        // The range a readiness timeout accepts, as a refusal states it.
        const val ACCEPTED_TIMEOUTS = "at least 1ms and at most 24d 20h 31m 23.647s"
    }
}
