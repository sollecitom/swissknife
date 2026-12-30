package sollecitom.libs.swissknife.kotlin.failure.policy

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block]; if it throws anything, fatal failures included, runs [cleanUp] with that failure and rethrows it, with any failure of [cleanUp] suppressed onto it through [addSuppressedFailureOf].
 *
 * [block] may suspend; [cleanUp] runs on the calling thread and can't. In a coroutine, [cleanUp] shouldn't make interruptible blocking calls, since an interruption it throws sets that thread's flag again.
 */
inline fun <RESULT> rethrowingAfter(crossinline cleanUp: (Throwable) -> Unit, block: () -> RESULT): RESULT = try {
    block()
} catch (failure: Throwable) {
    failure.addSuppressedFailureOf { cleanUp(failure) }
    throw failure
}

/**
 * The coroutine form of [rethrowingAfter], for a cleanup that has to suspend, such as rolling back a transaction: runs [block]; if it throws anything, fatal failures and cancellations
 * included, runs [cleanUp] with that failure and rethrows it. A fatal failure the JDK's transport wrappers carry is the one handed to [cleanUp] and rethrown, with the wrapper suppressed
 * onto it, as the policy's other forms pass it on.
 *
 * What [cleanUp] throws never hides a fatal failure:
 * 1. a fatal failure of [cleanUp] is thrown instead, with the failure suppressed onto it, whatever [block] threw. A fatal failure can be shared, so, as where the policy unwraps one,
 *    only one failure is ever suppressed onto it, and only if it carries none yet; the runtime's own fatal failures take none at all, so with one of those the failure is lost;
 * 2. any other failure of [cleanUp] is suppressed onto the failure (never onto itself), except when that's the caller's own cancellation, which the caller's scope may share with other
 *    coroutines and reuse: then it's dropped, a consequence of the cancellation, as [suspendCatchingFailures] drops a failure the cancellation caused. A cancellation thrown while the
 *    caller is still active is the block's own, such as a timeout's, and keeps the cleanup's failure: losing a rollback's failure after a timeout costs more than the rare cancellation
 *    many awaiting coroutines share, that of one cancelled `Deferred`.
 *
 * [cleanUp] runs in the caller's context, so if the caller is cancelled it suspends only as far as that context allows: a cleanup that must finish whatever happens runs itself under
 * `NonCancellable`. It never sets the interrupt flag, for the reason [suspendCatchingFailures] gives.
 */
suspend inline fun <RESULT> suspendRethrowingAfter(crossinline cleanUp: suspend (Throwable) -> Unit, block: () -> RESULT): RESULT = try {
    block()
} catch (thrown: Throwable) {
    val failure = thrown.unwrappedIfCarryingAFatalFailure()
    val cleanUpFailure = try {
        cleanUp(failure)
        null
    } catch (cleanUpFailure: Throwable) {
        cleanUpFailure
    }
    throw failureAfterCleanUp(failure, cleanUpFailure, callerCancelled = !currentCoroutineContext().isActive)
}

// What suspendRethrowingAfter throws once its cleanup has run, as its KDoc says. Binary API: consumers' inlined calls link to it, so renaming it or changing its signature breaks them.
@PublishedApi
internal fun failureAfterCleanUp(failure: Throwable, cleanUpFailure: Throwable?, callerCancelled: Boolean): Throwable {

    if (cleanUpFailure == null || cleanUpFailure === failure) return failure
    // Read once: reading it runs the thrower's code (a wrapper's getCause), which could answer differently a second time.
    val fatalCleanUpFailure = cleanUpFailure.fatalFailure
    return when {
        fatalCleanUpFailure != null && !failure.isFatal -> fatalCleanUpFailure.also { fatal ->
            // The block's failure says more than how the fatal failure travelled, so it's the one suppressed when only one can be.
            fatal.addSuppressedIfItHasNone(failure)
            if (cleanUpFailure !== fatal) fatal.addSuppressedIfItHasNone(cleanUpFailure)
        }
        failure is CancellationException && callerCancelled -> failure
        failure.isFatal -> failure.also { it.addSuppressedIfItHasNone(cleanUpFailure) }
        else -> failure.also { it.addSuppressed(cleanUpFailure) }
    }
}
