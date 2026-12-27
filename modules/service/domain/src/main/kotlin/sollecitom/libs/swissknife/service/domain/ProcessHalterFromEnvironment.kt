package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import kotlin.time.Duration

/** How long a halted process waits for an orderly exit before it's forced to stop. Keep it within the time the orchestrator allows a process to terminate. */
val EnvironmentKey.shutdownGracePeriod: Key<Duration> get() = shutdownGracePeriodKey

/** A process halter waiting for an orderly exit as long as [environment] sets as the [shutdownGracePeriod]. */
fun ProcessHalter.Companion.fromEnvironment(environment: Environment) = ProcessHalter(shutdownGracePeriod = EnvironmentKey.shutdownGracePeriod(environment))

private val shutdownGracePeriodKey = EnvironmentKey.duration().defaulted("shutdown.grace.period", ProcessHalter.defaultShutdownGracePeriod)
