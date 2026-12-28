package sollecitom.libs.swissknife.security.scan

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures

internal sealed interface Attempt<out VALUE> {

    data class Succeeded<out VALUE>(val value: VALUE) : Attempt<VALUE>

    data class Failed(val cause: Exception, val output: String) : Attempt<Nothing>
}

internal sealed interface RetryOutcome<out VALUE> {

    data class Succeeded<out VALUE>(val value: VALUE) : RetryOutcome<VALUE>

    data class GaveUp(val attempts: Int, val lastFailure: Attempt.Failed) : RetryOutcome<Nothing>
}

internal fun <VALUE> attemptWithRetries(maximumAttempts: Int, isWorthRetrying: (Attempt.Failed) -> Boolean, beforeRetry: (Attempt.Failed, attemptsLeft: Int) -> Unit, attempt: () -> Attempt<VALUE>): RetryOutcome<VALUE> {

    var attempts = 0
    while (true) {
        attempts++
        when (val outcome = attempt()) {
            is Attempt.Succeeded -> return RetryOutcome.Succeeded(outcome.value)
            is Attempt.Failed -> {
                val attemptsLeft = maximumAttempts - attempts
                if (attemptsLeft == 0 || !isWorthRetrying(outcome)) return RetryOutcome.GaveUp(attempts, outcome)
                beforeRetry(outcome, attemptsLeft)
            }
        }
    }
}

/**
 * Runs [attempt], then [release] whatever happened, through the failure policy.
 * A release that fails after a failed attempt is suppressed onto the attempt's cause; otherwise, as after a successful attempt whose result still stands, it goes to [onReleaseFailure].
 * When the attempt throws, that failure is what the caller gets, with any release failure suppressed onto it, even a fatal one.
 */
internal fun <VALUE> attemptReleasing(release: () -> Unit, onReleaseFailure: (Throwable) -> Unit, attempt: () -> Attempt<VALUE>): Attempt<VALUE> {

    val outcome = try {
        attempt()
    } catch (thrown: Throwable) {
        releaseAfter(thrown, release)
        throw thrown
    }
    catchingFailures(release).onFailure { failure -> outcome.keepReleaseFailure(failure, onReleaseFailure) }
    return outcome
}

private fun releaseAfter(thrown: Throwable, release: () -> Unit) {

    try {
        release()
    } catch (releaseFailure: Throwable) {
        // Outside the failure policy because the policy rethrows fatal failures, which would replace the attempt's own: here every release failure is suppressed onto it.
        if (releaseFailure is InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (releaseFailure !== thrown) {
            thrown.addSuppressed(releaseFailure)
        }
    }
}

private fun Attempt<*>.keepReleaseFailure(failure: Throwable, onReleaseFailure: (Throwable) -> Unit) = when (this) {
    is Attempt.Failed -> cause.addSuppressed(failure)
    is Attempt.Succeeded -> onReleaseFailure(failure)
}
