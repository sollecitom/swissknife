package sollecitom.libs.swissknife.readiness.domain

import sollecitom.libs.swissknife.core.domain.text.Name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A component that can report whether it is ready to serve traffic. */
interface ReadinessAware {

    val readinessCheckName: Name

    val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult
}

/** How long a readiness check may take before it counts as failed, unless its caller says otherwise. A check that never answers, such as one through a closed client, fails after it instead of hanging. */
val defaultReadinessTimeout: Duration = 5.seconds

/** Checks this component's readiness once, counting it as failed if the check doesn't answer within [timeout]. */
suspend fun ReadinessAware.checkReadiness(timeout: Duration = defaultReadinessTimeout): ReadinessCheckResult = withTimeoutOrNull(timeout) { readinessCheck() } ?: ReadinessCheckResult.Failed("Readiness check of '${readinessCheckName.value}' timed out after $timeout.")

/**
 * Checks the readiness of all these components at once, each counting as failed if it doesn't answer within [timeout].
 * Gives the first failure as soon as it comes, cancelling the checks still running, or [ReadinessCheckResult.Passed] once every check passed.
 */
suspend fun Iterable<ReadinessAware>.checkReadiness(timeout: Duration = defaultReadinessTimeout): ReadinessCheckResult = map { it.readinessResult(timeout) }.merge().firstOrNull { !it.passed } ?: ReadinessCheckResult.Passed

private fun ReadinessAware.readinessResult(timeout: Duration) = flow { emit(checkReadiness(timeout)) }

/** A component that requires an established connection before it can operate. */
interface RequiresConnection {

    suspend fun awaitConnection()
}
