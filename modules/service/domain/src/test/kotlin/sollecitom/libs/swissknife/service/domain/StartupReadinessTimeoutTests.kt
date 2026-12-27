package sollecitom.libs.swissknife.service.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import kotlin.time.Duration.Companion.minutes

@TestInstance(PER_CLASS)
class StartupReadinessTimeoutTests {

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
}
