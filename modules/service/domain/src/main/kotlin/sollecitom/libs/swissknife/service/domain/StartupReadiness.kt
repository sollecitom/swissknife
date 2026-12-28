package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long a service starting up waits for its driven adapters to report ready before it refuses to start, unless configured otherwise.
 * Long enough to cover the clients' own warm-up (a lazy first connection, name resolution, TLS, a first lookup) as well as the dependency answering.
 */
val defaultStartupReadinessTimeout: Duration = 30.seconds

/**
 * How long a service starting up waits for its driven adapters to report ready before it refuses to start, such as `30s`.
 * It bounds the startup check only: the health endpoint's readiness checks have their own, shorter bound, within the orchestrator's probe timeout.
 */
val EnvironmentKey.startupReadinessTimeout: Key<Duration> get() = startupReadinessTimeoutKey

/**
 * Checks the readiness of all these driven adapters at once, as a starting service does, each counting as failed if it doesn't answer within the [startupReadinessTimeout] [environment] sets.
 * Refuses a timeout outside `1ms` to `Int.MAX_VALUE` milliseconds, `Infinity` among them, before checking anything, so a check never waits for ever.
 * It's a one-off check, called once at start-up: checking again and again, as the health endpoint does, keeps one `readinessProbes` group instead.
 */
suspend fun Iterable<ReadinessAware>.checkStartupReadiness(environment: Environment): ReadinessCheckResult = checkReadiness(timeout = startupReadinessTimeoutIn(environment))

private fun startupReadinessTimeoutIn(environment: Environment): Duration {

    val problems = ConfigurationProblems()
    val timeout = problems.within(EnvironmentKey.startupReadinessTimeout, environment, accepted = durationsInWholeMilliseconds)
    problems.reportAndRefuseIfAny()
    return timeout!!
}

// Declared after the default it reads, which would otherwise still be unset.
private val startupReadinessTimeoutKey = EnvironmentKey.duration().defaulted("startup.readiness.timeout", defaultStartupReadinessTimeout)
