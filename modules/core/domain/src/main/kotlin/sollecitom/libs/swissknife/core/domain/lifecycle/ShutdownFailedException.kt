package sollecitom.libs.swissknife.core.domain.lifecycle

/** Thrown at the end of a shutdown in which components failed to stop. Its message names each of them, and each failure is among its suppressed exceptions. */
class ShutdownFailedException internal constructor(failures: List<FailureToStop>) : RuntimeException(failures.message()) {

    init {
        failures.forEach { failure -> addSuppressed(failure.cause) }
    }

    companion object
}

/** A component that failed to stop, by the name it logged under, and why. */
internal class FailureToStop(val componentName: String, val cause: Throwable)

private fun List<FailureToStop>.message() = "failed to stop ${joinToString { it.componentName }}"
