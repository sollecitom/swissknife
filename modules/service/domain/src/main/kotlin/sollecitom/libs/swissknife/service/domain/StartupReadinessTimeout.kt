package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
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

// Declared after the default it reads, which would otherwise still be unset.
private val startupReadinessTimeoutKey = EnvironmentKey.duration().defaulted("startup.readiness.timeout", defaultStartupReadinessTimeout)
