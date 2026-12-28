package sollecitom.libs.swissknife.readiness.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CoroutineScope
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name

@TestInstance(PER_CLASS)
class ComponentReadinessTests {

    @Test
    fun `printing the readiness of a component that's ready`() {

        val readiness = ComponentReadiness(component = readinessAware("database"), result = ReadinessCheckResult.Passed)

        assertThat(readiness.toString()).isEqualTo("'database' is ready")
    }

    @Test
    fun `printing the readiness of a component that isn't ready`() {

        val readiness = ComponentReadiness(component = readinessAware("broker"), result = ReadinessCheckResult.Failed("unreachable"))

        assertThat(readiness.toString()).isEqualTo("'broker' isn't ready: unreachable")
    }

    private fun readinessAware(name: String) = object : ReadinessAware {
        override val readinessCheckName = Name(name)
        override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult = { ReadinessCheckResult.Passed }
    }
}
