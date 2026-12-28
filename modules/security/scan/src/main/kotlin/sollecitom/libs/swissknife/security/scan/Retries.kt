package sollecitom.libs.swissknife.security.scan

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures

internal sealed interface Attempt<out T> {

    data class Succeeded<out T>(val value: T) : Attempt<T>

    data class Failed(val cause: Exception, val output: String) : Attempt<Nothing>
}

internal sealed interface RetryOutcome<out T> {

    data class Succeeded<out T>(val value: T) : RetryOutcome<T>

    data class GaveUp(val attempts: Int, val lastFailure: Attempt.Failed) : RetryOutcome<Nothing>
}

internal fun <T> attemptWithRetries(maximumAttempts: Int, isWorthRetrying: (Attempt.Failed) -> Boolean, beforeRetry: (Attempt.Failed, attemptsLeft: Int) -> Unit, attempt: () -> Attempt<T>): RetryOutcome<T> {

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
 */
internal fun <T> attemptReleasing(release: () -> Unit, onReleaseFailure: (Throwable) -> Unit, attempt: () -> Attempt<T>): Attempt<T> {

    var outcome: Attempt<T>? = null
    try {
        outcome = attempt()
        return outcome
    } finally {
        catchingFailures(release).onFailure { failure -> outcome.keepReleaseFailure(failure, onReleaseFailure) }
    }
}

private fun Attempt<*>?.keepReleaseFailure(failure: Throwable, onReleaseFailure: (Throwable) -> Unit) = when (this) {
    is Attempt.Failed -> cause.addSuppressed(failure)
    else -> onReleaseFailure(failure)
}
