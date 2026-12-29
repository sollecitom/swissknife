package sollecitom.libs.swissknife.kotlin.failure.policy

/**
 * Runs [step] on this thread and adds whatever it throws, fatal failures included, to this failure's suppressed ones (never this failure itself), so this failure stays the one its caller sees.
 *
 * Closing after a failure uses it: the first failure is the one to report, and a later one, even a fatal one, must not replace it.
 * An interruption also sets the thread's interrupt flag again, since [step] runs on this very thread.
 */
fun Throwable.addSuppressedFailureOf(step: () -> Unit) {

    try {
        step()
    } catch (failure: Throwable) {
        if (failure is InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (failure !== this) {
            addSuppressed(failure)
        }
    }
}
