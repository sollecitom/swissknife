@file:MustUseReturnValues

package sollecitom.libs.swissknife.kotlin.failure.policy

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The failure policy for the top of a long-running coroutine, where nothing above can handle a failure: returns whatever [block] throws, fatal failures included, so the owner can halt.
 *
 * A fatal failure is returned even while the caller is being cancelled, so an out-of-memory error during a stop still halts. A JDK transport wrapper carrying one is returned as the fatal failure it carries, with the wrapper suppressed onto it.
 * Any other failure while the caller is no longer active is the caller's own cancellation showing through, which is rethrown.
 * It never sets the interrupt flag, for the reason [suspendCatchingFailures] gives.
 * What the caller does with the failure (`.onFailure(::halt)`) runs outside the policy: a handler that throws ends the caller's coroutine with that failure.
 */
suspend fun <RESULT> suspendCatchingEverything(block: suspend () -> RESULT): Result<RESULT> = try {
    Result.success(block())
} catch (failure: Throwable) {
    if (!failure.isFatal) {
        currentCoroutineContext().ensureActive()
    }
    Result.failure(failure.unwrappedIfCarryingAFatalFailure())
}
