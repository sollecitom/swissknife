package sollecitom.libs.swissknife.readiness.domain

import sollecitom.libs.swissknife.core.domain.text.Name
import kotlinx.coroutines.CoroutineScope
import kotlin.time.Duration

/** A component that can report whether it is ready to serve traffic. */
interface ReadinessAware {

    val readinessCheckName: Name

    /**
     * Checks once whether this component is ready. It must suspend, not block, and must bound any blocking call it can't avoid: use the client's asynchronous calls, awaiting their futures or publishers.
     * Its callers cancel it at their timeout, which ends a suspending check at once. A blocking call can't be cancelled: it keeps its thread until it returns, and until then the component reports “still blocked” to every readiness probe.
     * That's the trade-off of keeping readiness and liveness apart: a call that never returns leaves the component not ready for ever, and as liveness doesn't read readiness, the orchestrator never restarts the process for it.
     */
    val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult
}

/**
 * Checks this component's readiness once, as [readinessProbes] does, counting it as failed if the check throws or doesn't answer within [timeout], so a check that never answers, such as one through a closed client, fails instead of hanging.
 * It's for a one-off check, called once: it creates its probe and closes it afterwards. Checking again and again, as a health endpoint does, keeps one [readinessProbes] group instead, so a slow check is joined instead of started anew.
 * A cancellation of the caller passes through, cancelling the check. The caller always says how long: a service reads its startup and health bounds from its configuration.
 */
suspend fun ReadinessAware.checkReadiness(timeout: Duration): ReadinessCheckResult = listOf(this).checkReadiness(timeout)

/**
 * Checks the readiness of all these components once, at once, as [readinessProbes] does, so a component's check that throws, blocks or never answers fails on its own without holding up the others.
 * Gives the first failure as soon as it comes, cancelling the checks still running, or [ReadinessCheckResult.Passed] once every check passed.
 * It's for a one-off check, such as a service's at start-up, called once: it creates its probes and closes them afterwards. Checking again and again, as a health endpoint does, keeps one [readinessProbes] group instead.
 */
suspend fun Iterable<ReadinessAware>.checkReadiness(timeout: Duration): ReadinessCheckResult = readinessProbes(timeout).use { probes -> probes.firstFailure() ?: ReadinessCheckResult.Passed }

/** A component that requires an established connection before it can operate. */
interface RequiresConnection {

    suspend fun awaitConnection()
}
