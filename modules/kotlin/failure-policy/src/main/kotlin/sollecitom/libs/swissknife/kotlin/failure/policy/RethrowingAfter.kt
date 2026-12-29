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
