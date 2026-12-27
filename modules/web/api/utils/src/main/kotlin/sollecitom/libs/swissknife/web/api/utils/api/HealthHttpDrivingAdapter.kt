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

    data class Configuration(val requestedPort: RequestedPort) {

        companion object {
            val requestedPortKey = EnvironmentKey.healthPort

            fun from(environment: Environment, key: Key<RequestedPort> = requestedPortKey) = Configuration(requestedPort = key(environment))
        }
    }

    companion object : Loggable()
}

/** Creates a health adapter listening on the health port configured in [environment], serving [checks] and the metrics in [meterRegistry]. */
fun HealthHttpDrivingAdapter.Companion.create(environment: Environment, meterRegistry: PrometheusMeterRegistry, checks: Set<ReadinessCheck> = emptySet(), renderer: ReadinessCheckResultRenderer = DefaultReadinessCheckResultRenderer): HealthHttpDrivingAdapter = HealthHttpDrivingAdapter(HealthHttpDrivingAdapter.Configuration.from(environment), meterRegistry, checks, renderer)
