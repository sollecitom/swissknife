package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.core.domain.lifecycle.HaltingState
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import kotlin.time.Duration

/** How long a halted process waits for an orderly exit before it's forced to stop, from `1ms` to `Int.MAX_VALUE` milliseconds. Keep it within the time the orchestrator allows a process to terminate. */
val EnvironmentKey.shutdownGracePeriod: Key<Duration> get() = shutdownGracePeriodKey

/**
 * The process's halter, waiting for an orderly exit as long as [environment] sets as the [shutdownGracePeriod]; a period outside its range is refused, so a halted process is always forced to stop in time.
 * It shares [HaltingState.process] with every other halter this builds and with [ProcessHalter.system], so the first halt in the process wins. Build it once, in a service's starter, and pass it to everything that can halt.
 */
fun ProcessHalter.Companion.fromEnvironment(environment: Environment): ProcessHalter {

    val problems = ConfigurationProblems()
    val shutdownGracePeriod = problems.within(EnvironmentKey.shutdownGracePeriod, environment, accepted = ProcessHalter.acceptedShutdownGracePeriods)
    problems.reportAndRefuseIfAny()
    return ProcessHalter.standard(state = HaltingState.process, shutdownGracePeriod = shutdownGracePeriod!!)
}

private val shutdownGracePeriodKey = EnvironmentKey.duration().defaulted("shutdown.grace.period", ProcessHalter.defaultShutdownGracePeriod)
