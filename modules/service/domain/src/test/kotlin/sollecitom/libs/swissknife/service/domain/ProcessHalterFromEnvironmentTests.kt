package sollecitom.libs.swissknife.service.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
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
}
