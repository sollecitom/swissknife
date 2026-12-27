package sollecitom.libs.swissknife.readiness.domain

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.prop
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/* Checks run on Dispatchers.IO, so these tests run in real time, with short timeouts. */
@TestInstance(PER_CLASS)
class ReadinessAwareTests {

    @Test
    fun `checking the readiness of components that are all ready`() = test {

        val components = setOf(readinessAware("database") { ReadinessCheckResult.Passed }, readinessAware("broker") { ReadinessCheckResult.Passed })

        val result = components.checkReadiness(timeout = LONG_ENOUGH)

        assertThat(result).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `checking the readiness of components one of which isn't ready while another never answers`() = test {

        val failure = ReadinessCheckResult.Failed("unreachable")
        val components = setOf(readinessAware("database") { awaitCancellation() }, readinessAware("broker") { failure })

        val result = components.checkReadiness(timeout = LONG_ENOUGH)

        assertThat(result).isEqualTo(failure)
    }

    @Test
    fun `checking the readiness of components each of which waits for the other to be checked`() = test {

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

        val result = setOf(database, broker).checkReadiness(timeout = LONG_ENOUGH)

        assertThat(result).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `checking the readiness of a component that doesn't answer in time`() = test {

        val component = readinessAware("broker") { awaitCancellation() }

        val result = component.checkReadiness(timeout = SHORT_TIMEOUT)

        assertThat(result).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains(SHORT_TIMEOUT.toString())
    }

    @Test
    fun `checking the readiness of a component whose check throws`() = test {

        val component = readinessAware("broker") { throw IllegalStateException("broken client") }

        val result = component.checkReadiness(timeout = LONG_ENOUGH)

        assertThat(result).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains("IllegalStateException")
    }

    @Test
    fun `checking the readiness of a component whose check blocks its thread`() = test {

        val component = readinessAware("broker") {
            Thread.sleep(BLOCKING.inWholeMilliseconds)
            ReadinessCheckResult.Passed
        }

        val (result, took) = measureTimedValue { component.checkReadiness(timeout = SHORT_TIMEOUT) }

        assertThat(result).isInstanceOf<ReadinessCheckResult.Failed>()
        assertThat(took).isLessThan(BLOCKING)
    }

    @Test
    fun `checking the readiness of components one of which throws`() = test {

        val components = setOf(readinessAware("database") { ReadinessCheckResult.Passed }, readinessAware("broker") { throw IllegalStateException("broken client") })

        val result = components.checkReadiness(timeout = LONG_ENOUGH)

        assertThat(result).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains("broker")
    }

    private fun readinessAware(name: String, check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = Name(name)
        override val readinessCheck = check
    }

    private companion object {
        // Longer than any check here that answers takes, so only the checks' own results decide.
        val LONG_ENOUGH = 5.seconds

        // How long a check that never answers runs before it counts as failed: short, so the tests are quick.
        val SHORT_TIMEOUT = 300.milliseconds

        // How long a blocking check holds its thread: far longer than the short timeout, so only the timeout can end the check in time.
        val BLOCKING = 3.seconds
    }
}
