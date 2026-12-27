package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.core.domain.networking.Port
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.ddd.domain.hexagonal.DrivingAdapter
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.http4k.k8s.health.DefaultReadinessCheckResultRenderer
import org.http4k.k8s.health.ReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResultRenderer
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.defaultReadinessTimeout
import sollecitom.libs.swissknife.service.readiness.http4k.http4kReadinessChecks
import kotlin.time.Duration

/** A driving adapter that exposes health/readiness checks and Prometheus metrics on a dedicated HTTP port. Use [HealthHttpDrivingAdapter.Companion.create] to create one. */
class HealthHttpDrivingAdapter internal constructor(configuration: Configuration, meterRegistry: PrometheusMeterRegistry, checks: Set<ReadinessCheck>, renderer: ReadinessCheckResultRenderer) : DrivingAdapter.WithPortBinding {

    private val api = healthHttpApi(requestedPort = configuration.requestedPort, meterRegistry, checks = checks, renderer = renderer)
    override val port: Port get() = api.port

    override suspend fun start() {

        api.start()
        logger.info { "Started on port ${api.port.value}" }
    }

    override suspend fun stop() {

        api.stop()
    }

    /** Where the health endpoint listens, and how long each of its readiness checks may take before it counts as failed. */
    data class Configuration(val requestedPort: RequestedPort, val readinessTimeout: Duration) {

        companion object {
            val requestedPortKey = EnvironmentKey.healthPort
            val readinessTimeoutKey = EnvironmentKey.healthReadinessTimeout

            fun from(environment: Environment, key: Key<RequestedPort> = requestedPortKey) = Configuration(requestedPort = key(environment), readinessTimeout = readinessTimeoutKey(environment))
        }
    }

    companion object : Loggable()
}

/**
 * How long each readiness check the health endpoint runs may take before it counts as failed, such as `5s`.
 * Keep it below the orchestrator's readiness probe timeout, so a slow dependency shows as not ready, with its reason, instead of as a probe that timed out.
 * It doesn't bound the startup check, which has its own setting.
 */
val EnvironmentKey.healthReadinessTimeout: Key<Duration> get() = healthReadinessTimeoutKey

/** Creates a health adapter listening on the health port configured in [environment], serving the readiness of [checks], each bounded as [environment] configures, and the metrics in [meterRegistry]. */
fun HealthHttpDrivingAdapter.Companion.create(environment: Environment, meterRegistry: PrometheusMeterRegistry, checks: Set<ReadinessAware> = emptySet(), renderer: ReadinessCheckResultRenderer = DefaultReadinessCheckResultRenderer): HealthHttpDrivingAdapter {

    val configuration = HealthHttpDrivingAdapter.Configuration.from(environment)
    return HealthHttpDrivingAdapter(configuration, meterRegistry, checks.http4kReadinessChecks(timeout = configuration.readinessTimeout), renderer)
}

private val healthReadinessTimeoutKey = EnvironmentKey.duration().defaulted("health.readiness.timeout", defaultReadinessTimeout)
