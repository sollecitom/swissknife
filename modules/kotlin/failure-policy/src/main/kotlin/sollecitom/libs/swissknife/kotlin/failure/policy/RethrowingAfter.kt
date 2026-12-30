package sollecitom.libs.swissknife.kotlin.failure.policy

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
 * included, runs [cleanUp] with that failure and rethrows it, with anything [cleanUp] throws, fatal failures included, suppressed onto it (never onto itself), so it stays the one its
 * caller sees.
 *
 * [cleanUp] runs in the caller's context, so if the caller is cancelled it suspends only as far as that context allows: a cleanup that must finish whatever happens runs itself under
 * `NonCancellable`. It never sets the interrupt flag, for the reason [suspendCatchingFailures] gives.
 */
suspend inline fun <RESULT> suspendRethrowingAfter(crossinline cleanUp: suspend (Throwable) -> Unit, block: () -> RESULT): RESULT = try {
    block()
} catch (failure: Throwable) {
    try {
        cleanUp(failure)
    } catch (cleanUpFailure: Throwable) {
        if (cleanUpFailure !== failure) {
            failure.addSuppressed(cleanUpFailure)
        }
    }
    throw failure
}
