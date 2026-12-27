package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.prop
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class HealthHttpDrivingAdapterTests {

    @Test
    fun `reading the configuration from an environment that sets only the port`() {

        val configuration = HealthHttpDrivingAdapter.Configuration.from(Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT))

        assertThat(configuration.readinessTimeout).isEqualTo(defaultHealthReadinessTimeout)
    }

    @Test
    fun `attempting to read a configuration with an invalid port and a readiness timeout of zero`() {

        val environment = Environment.from(EnvironmentKey.healthPort.name to "eighty", EnvironmentKey.healthReadinessTimeout.name to "0s")

        val attempt = runCatching { HealthHttpDrivingAdapter.Configuration.from(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            InvalidValue(setting = "health.port"),
            OutOfRange(setting = "health.readiness.timeout", value = "0s", accepts = "positive"),
        )
    }

    @Test
    fun `asking for readiness when several checks don't answer`() = test {

        val environment = Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT, EnvironmentKey.healthReadinessTimeout.name to READINESS_TIMEOUT.toString())
        val checks = (1..UNANSWERING_CHECKS).map { index -> readinessAware(Name("dependency $index")) { awaitCancellation() } }.toSet()
        val adapter = HealthHttpDrivingAdapter.create(environment = environment, meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), checks = checks)
        adapter.start()

        try {
            val (response, took) = measureTimedValue { JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness")) }

            assertThat(response.status).isEqualTo(Status.SERVICE_UNAVAILABLE)
            assertThat(took).isLessThan(defaultHealthReadinessTimeout)
        } finally {
            adapter.stop()
        }
    }

    private fun readinessAware(name: Name, check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = name
        override val readinessCheck = check
    }

    private companion object {
        // Lets the operating system choose a free port.
        const val RANDOM_PORT = "0"

        // Short, so a check that never answers fails quickly; with the checks run one after another, or at the default bound, the request would take longer than the default.
        val READINESS_TIMEOUT = 1.seconds

        // More checks than the default bound has seconds, so running them one after another would take longer than it.
        const val UNANSWERING_CHECKS = 6
    }
}
