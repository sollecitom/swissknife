package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import sollecitom.libs.swissknife.core.domain.lifecycle.HaltingState
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.lifecycle.StandardProcessHalter
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class ProcessHalterFromEnvironmentTests {

    @Test
    fun `reading the shutdown grace period from an environment that doesn't set it`() {

        val gracePeriod = EnvironmentKey.shutdownGracePeriod(Environment.EMPTY)

        assertThat(gracePeriod).isEqualTo(ProcessHalter.defaultShutdownGracePeriod)
    }

    @Test
    fun `reading the shutdown grace period from an environment that sets it`() {

        val environment = Environment.from(mapOf(EnvironmentKey.shutdownGracePeriod to "45s"))

        val gracePeriod = EnvironmentKey.shutdownGracePeriod(environment)

        assertThat(gracePeriod).isEqualTo(45.seconds)
    }

    @Test
    fun `attempting to create a process halter with a negative shutdown grace period`() {

        val environment = Environment.from(mapOf(EnvironmentKey.shutdownGracePeriod to "-1s"))

        val attempt = catchingFailures { ProcessHalter.fromEnvironment(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = EnvironmentKey.shutdownGracePeriod.name, value = "-1s", accepts = ACCEPTED_PERIODS))
    }

    @Test
    fun `attempting to create a process halter with a shutdown grace period of zero`() {

        val environment = Environment.from(mapOf(EnvironmentKey.shutdownGracePeriod to "0s"))

        val attempt = catchingFailures { ProcessHalter.fromEnvironment(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = EnvironmentKey.shutdownGracePeriod.name, value = "0s", accepts = ACCEPTED_PERIODS))
    }

    @Test
    fun `attempting to create a process halter with an unbounded shutdown grace period`() {

        val environment = Environment.from(mapOf(EnvironmentKey.shutdownGracePeriod to "Infinity"))

        val attempt = catchingFailures { ProcessHalter.fromEnvironment(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = EnvironmentKey.shutdownGracePeriod.name, value = "Infinity", accepts = ACCEPTED_PERIODS))
    }

    // Allowed because it only reads which state the halter holds: no test may change the process's halting state or halt through it.
    @Test
    fun `a process halter from the environment uses the process's halting state`() {

        val halter = ProcessHalter.fromEnvironment(Environment.EMPTY)

        assertThat(halter).isInstanceOf<StandardProcessHalter>().prop(StandardProcessHalter::state).isSameInstanceAs(HaltingState.process)
    }

    private companion object {
        val ACCEPTED_PERIODS = "at least ${durationsInWholeMilliseconds.start} and at most ${durationsInWholeMilliseconds.endInclusive}"
    }
}
