package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertThat
import assertk.assertions.isEqualTo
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
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.defaultReadinessTimeout
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.milliseconds

@TestInstance(PER_CLASS)
class HealthHttpDrivingAdapterTests {

    @Test
    fun `reading the readiness timeout from an environment that doesn't set it`() {

        val configuration = HealthHttpDrivingAdapter.Configuration.from(Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT))

        assertThat(configuration.readinessTimeout).isEqualTo(defaultReadinessTimeout)
    }

    @Test
    fun `a check that doesn't answer within the configured readiness timeout reports not ready`() = test {

        val environment = Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT, EnvironmentKey.healthReadinessTimeout.name to READINESS_TIMEOUT.toString())
        val adapter = HealthHttpDrivingAdapter.create(environment = environment, meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), checks = setOf(readinessAware { awaitCancellation() }))
        adapter.start()

        val response = JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness"))

        assertThat(response.status).isEqualTo(Status.SERVICE_UNAVAILABLE)
        adapter.stop()
    }

    private fun readinessAware(check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = Name("dependency")
        override val readinessCheck = check
    }

    private companion object {
        // Lets the operating system choose a free port.
        const val RANDOM_PORT = "0"

        // Short, so a check that never answers fails quickly; far shorter than the test's own timeout, so only this bound can end it.
        val READINESS_TIMEOUT = 200.milliseconds
    }
}
