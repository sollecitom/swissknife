@file:MustUseReturnValues

package sollecitom.libs.swissknife.kotlin.failure.policy

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The failure policy for code that runs on a thread of its own: runs [block] and returns what it returned, or the failure it threw.
 *
 * It passes on what no caller can handle by rethrowing it: the runtime's own fatal failures ([VirtualMachineError], such as running out of memory, and [LinkageError]).
 * An [InterruptedException] is returned as a failure with the thread's interrupt flag set again, so the code above still sees the interruption.
 * A [java.util.concurrent.CancellationException] is returned as a failure: in blocking code it means a task the block waited on was cancelled, which the caller can handle like any other failure.
 * Unlike a hand-written catch-all that rethrows every [Error], it returns an [AssertionError] or a [NotImplementedError] as a failure.
 * In coroutine code, use [suspendCatchingFailures] instead, even around code that doesn't suspend: setting the interrupt flag again is right on a thread of one's own and wrong on a dispatcher's worker.
 */
fun <RESULT> catchingFailures(block: () -> RESULT): Result<RESULT> = try {
    Result.success(block())
} catch (failure: Throwable) {
    failure.rethrowIfFatal()
    failure.keepInterruption()
    Result.failure(failure)
}

/**
 * The failure policy for coroutines: runs [block] and returns what it returned, or the failure it threw.
 *
 * When the caller is no longer active, whatever [block] threw is the caller's own cancellation showing through, so it rethrows the caller's cancellation instead of returning a failure.
 * While the caller is still active, a cancellation [block] throws is the block's own failure (a timeout expiring inside it, or a task it awaited being cancelled), returned like any other.
 * Under `NonCancellable` the caller is always active, so every cancellation is returned as a failure.
 * The runtime's fatal failures are rethrown, even while the caller is being cancelled.
 * An [InterruptedException] is returned as a failure and the interrupt flag is left alone: in a coroutine the catch can run on another thread than the interrupted one,
 * and a dispatcher's worker clears the flag only when it parks, so setting it again would interrupt whatever runs next on that thread (`runBlocking` even cancels itself on a set flag).
 */
suspend fun <RESULT> suspendCatchingFailures(block: suspend () -> RESULT): Result<RESULT> = try {
    Result.success(block())
} catch (failure: Throwable) {
    failure.rethrowIfFatal()
    currentCoroutineContext().ensureActive()
    Result.failure(failure)
}

/** Rethrows this failure unless it is an [Exception]: for a site that translates exceptions and lets every [Error] pass, as a catch of `Exception` did. */
fun <RESULT> Result<RESULT>.exceptionsOnly(): Result<RESULT> = onFailure { failure ->
    if (failure !is Exception) {
        throw failure
    }
}

private fun Throwable.rethrowIfFatal() {

    if (isFatal) {
        throw this
    }
}

private fun Throwable.keepInterruption() {

    if (this is InterruptedException) {
        Thread.currentThread().interrupt()
    }
}
