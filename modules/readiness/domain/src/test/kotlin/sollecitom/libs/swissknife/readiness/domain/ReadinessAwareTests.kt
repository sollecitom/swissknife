package sollecitom.libs.swissknife.readiness.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name

@TestInstance(PER_CLASS)
class ReadinessAwareTests {

    @Test
    fun `checking the readiness of components that are all ready`() = runTest {

        val components = setOf(readinessAware("database") { ReadinessCheckResult.Passed }, readinessAware("broker") { ReadinessCheckResult.Passed })

        val result = components.checkReadiness()

        assertThat(result).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `checking the readiness of components one of which isn't ready while another never answers`() = runTest {

        val failure = ReadinessCheckResult.Failed("unreachable")
        val components = setOf(readinessAware("database") { awaitCancellation() }, readinessAware("broker") { failure })

        val result = components.checkReadiness()

        assertThat(result).isEqualTo(failure)
    }

    @Test
    fun `checking the readiness of components each of which waits for the other to be checked`() = runTest {

        val databaseChecked = CompletableDeferred<Unit>()
        val brokerChecked = CompletableDeferred<Unit>()
        val database = readinessAware("database") {
            databaseChecked.complete(Unit)
            brokerChecked.await()
            ReadinessCheckResult.Passed
        }
        val broker = readinessAware("broker") {
            brokerChecked.complete(Unit)
            databaseChecked.await()
            ReadinessCheckResult.Passed
        }

        val result = setOf(database, broker).checkReadiness()

        assertThat(result).isEqualTo(ReadinessCheckResult.Passed)
    }

    private fun readinessAware(name: String, check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = Name(name)
        override val readinessCheck = check
    }
}
