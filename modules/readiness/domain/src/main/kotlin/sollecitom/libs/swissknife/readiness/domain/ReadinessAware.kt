package sollecitom.libs.swissknife.readiness.domain

import sollecitom.libs.swissknife.core.domain.text.Name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration

/** A component that can report whether it is ready to serve traffic. */
interface ReadinessAware {

    val readinessCheckName: Name

    val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult
}

/**
 * Checks this component's readiness once, on [Dispatchers.IO], counting it as failed if the check throws or doesn't answer within [timeout], so a check that never answers, such as one through a closed client, fails instead of hanging.
 * The answer comes within [timeout] even if the check blocks its thread: the check is then cancelled and left behind, though its thread stays busy until the blocking call returns.
 * A cancellation of the caller passes through, cancelling the check. The caller always says how long: a service reads its startup and health bounds from its configuration.
 */
suspend fun ReadinessAware.checkReadiness(timeout: Duration): ReadinessCheckResult {

    // Not a child of the caller, so a check blocking its thread can't keep the caller waiting past the timeout.
    val checking = CoroutineScope(Dispatchers.IO).async { checkCatchingFailures() }
    try {
        return withTimeoutOrNull(timeout) { checking.await() } ?: ReadinessCheckResult.Failed("Readiness check of '${readinessCheckName.value}' timed out after $timeout.")
    } finally {
        checking.cancel()
    }
}

/**
 * Checks the readiness of all these components at once, each as [ReadinessAware.checkReadiness] does, so a component's check that throws, blocks or never answers fails on its own without holding up the others.
 * Gives the first failure as soon as it comes, cancelling the checks still running, or [ReadinessCheckResult.Passed] once every check passed.
 */
suspend fun Iterable<ReadinessAware>.checkReadiness(timeout: Duration): ReadinessCheckResult = map { it.readinessResult(timeout) }.merge().firstOrNull { !it.passed } ?: ReadinessCheckResult.Passed

private fun ReadinessAware.readinessResult(timeout: Duration) = flow { emit(checkReadiness(timeout)) }

private suspend fun ReadinessAware.checkCatchingFailures(): ReadinessCheckResult = try {
    coroutineScope { readinessCheck() }
} catch (error: Exception) {
    currentCoroutineContext().ensureActive()
    ReadinessCheckResult.Failed("Readiness check of '${readinessCheckName.value}' threw ${error::class.simpleName}.")
}

/** A component that requires an established connection before it can operate. */
interface RequiresConnection {

    suspend fun awaitConnection()
}
