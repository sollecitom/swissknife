package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.networking.Port
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.ddd.domain.hexagonal.DrivingAdapter
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.http4k.k8s.health.DefaultReadinessCheckResultRenderer
import org.http4k.k8s.health.ReadinessCheckResultRenderer
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import org.http4k.k8s.health.ReadinessCheck
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessProbes
import sollecitom.libs.swissknife.readiness.domain.readinessProbes
import sollecitom.libs.swissknife.service.readiness.http4k.http4kReadinessCheck
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A driving adapter that exposes health/readiness checks and Prometheus metrics on a dedicated HTTP port. Use [HealthHttpDrivingAdapter.Companion.create] to create one. A stopped adapter can't be restarted: [stop] closes its readiness probes for good. */
class HealthHttpDrivingAdapter internal constructor(configuration: Configuration, meterRegistry: PrometheusMeterRegistry, checks: Set<ReadinessCheck>, private val probes: ReadinessProbes, renderer: ReadinessCheckResultRenderer, halter: ProcessHalter) : DrivingAdapter.WithPortBinding {

    private val api = healthHttpApi(requestedPort = configuration.requestedPort, meterRegistry, halter = halter, checks = checks, renderer = renderer)
    override val port: Port get() = api.port

    override suspend fun start() {

        api.start()
        logger.info { "Started on port ${api.port.value}" }
    }

    /** Cancels the readiness checks in flight, so requests waiting on them answer, then stops serving. A check truly blocked in a call keeps its thread until the call returns. */
    override suspend fun stop() {

        probes.close()
        api.stop()
    }

    /** Where the health endpoint listens, and how long its readiness checks, run at once, may take before each counts as failed. */
    data class Configuration(val requestedPort: RequestedPort, val readinessTimeout: Duration) {

        companion object {
            val requestedPortKey = EnvironmentKey.healthPort

            /** The configuration [environment] sets, refusing, every problem at once, a missing or invalid port and a readiness timeout outside `1ms` to `Int.MAX_VALUE` milliseconds, `Infinity` among them. */
            fun from(environment: Environment): Configuration {

                val problems = ConfigurationProblems()
                val requestedPort = problems.collecting { requestedPortKey(environment) }
                val readinessTimeout = problems.within(EnvironmentKey.healthReadinessTimeout, environment, accepted = durationsInWholeMilliseconds)
                problems.reportAndRefuseIfAny()
                return Configuration(requestedPort = requestedPort!!, readinessTimeout = readinessTimeout!!)
            }
        }
    }

    companion object : Loggable()
}

/** How long each of the health endpoint's readiness checks may take before it counts as failed, unless configured otherwise. */
val defaultHealthReadinessTimeout: Duration = 5.seconds

/**
 * How long each of the health endpoint's readiness checks may take before it counts as failed, such as `5s`.
 * The checks run at once, so a readiness request takes about this long at most, however many checks there are. It must stay under the orchestrator's readiness probe timeout, so a slow dependency shows as not ready, with its reason, instead of as a probe that timed out.
 * It doesn't bound the startup check, which has its own setting.
 */
val EnvironmentKey.healthReadinessTimeout: Key<Duration> get() = healthReadinessTimeoutKey

/** Creates a health adapter listening on the health port configured in [environment], serving the readiness of [checks], run at once and each bounded as [environment] configures, with at most one check in flight per component however often it's asked, and the metrics in [meterRegistry]; a fatal failure while serving a request goes to [halter], the process's one halter. */
fun HealthHttpDrivingAdapter.Companion.create(environment: Environment, meterRegistry: PrometheusMeterRegistry, halter: ProcessHalter, checks: Set<ReadinessAware> = emptySet(), renderer: ReadinessCheckResultRenderer = DefaultReadinessCheckResultRenderer): HealthHttpDrivingAdapter {

    val configuration = HealthHttpDrivingAdapter.Configuration.from(environment)
    val probes = checks.readinessProbes(timeout = configuration.readinessTimeout)
    val http4kChecks = when {
        checks.isEmpty() -> emptySet()
        else -> setOf(probes.http4kReadinessCheck())
    }
    return HealthHttpDrivingAdapter(configuration, meterRegistry, http4kChecks, probes, renderer, halter)
}

// Declared after the default it reads, which would otherwise still be unset.
private val healthReadinessTimeoutKey = EnvironmentKey.duration().defaulted("health.readiness.timeout", defaultHealthReadinessTimeout)
