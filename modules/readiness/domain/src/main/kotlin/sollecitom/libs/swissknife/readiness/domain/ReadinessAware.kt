package sollecitom.libs.swissknife.readiness.domain

import sollecitom.libs.swissknife.core.domain.text.Name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

/** A component that can report whether it is ready to serve traffic. */
interface ReadinessAware {

    val readinessCheckName: Name

    val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult
}

context(scope: CoroutineScope)
suspend fun ReadinessAware.checkReadiness(): ReadinessCheckResult = readinessCheck.invoke(scope)

/**
 * Checks the readiness of all these components at once.
 * Gives the first failure as soon as it comes, cancelling the checks still running, or [ReadinessCheckResult.Passed] once every check passed.
 */
suspend fun Iterable<ReadinessAware>.checkReadiness(): ReadinessCheckResult = map { it.readinessResult() }.merge().firstOrNull { !it.passed } ?: ReadinessCheckResult.Passed

private fun ReadinessAware.readinessResult() = flow { emit(coroutineScope { checkReadiness() }) }

/** A component that requires an established connection before it can operate. */
interface RequiresConnection {

    suspend fun awaitConnection()
}
