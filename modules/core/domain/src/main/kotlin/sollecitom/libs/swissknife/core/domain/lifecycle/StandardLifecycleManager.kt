package sollecitom.libs.swissknife.core.domain.lifecycle

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import sollecitom.libs.swissknife.kotlin.extensions.coroutines.nonCancellable
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass

/** The lifecycle manager services use unless they need another policy: it logs each component under its own name, through the process's logger factory, and stops it as [LifecycleManager.stopAll] describes. */
val LifecycleManager.Companion.standard: LifecycleManager get() = StandardLifecycleManager

private object StandardLifecycleManager : LifecycleManager {

    // Each call records its failures in a scope of its own, so concurrent shutdowns never see each other's.
    override suspend fun stopAll(steps: suspend ShutdownScope.() -> Unit) = nonCancellable {
        val shutdown = RecordingShutdownScope()
        try {
            shutdown.steps()
        } catch (failure: Throwable) {
            throw failure.withSuppressed(shutdown.failures)
        }
        shutdown.throwIfAnyFailed()
    }
}

private class RecordingShutdownScope : ShutdownScope {

    // Concurrent, as steps may stop components from coroutines of their own.
    private val recorded = ConcurrentLinkedQueue<FailureToStop>()

    val failures: List<FailureToStop> get() = recorded.toList()

    override suspend fun <COMPONENT : Any> stopping(component: COMPONENT, namedAfter: KClass<*>, stop: suspend COMPONENT.() -> Unit) {

        val logger = JvmLoggerFactory.forClass(namedAfter)
        logger.info { "Stopping" }
        try {
            component.stop()
            logger.info { "Stopped" }
        } catch (failure: Exception) {
            if (failure.isCancellationOfThisStep()) {
                throw failure
            }
            logger.error(error = failure) { "Failed to stop" }
            recorded += FailureToStop(componentName = logger.name, cause = failure)
        }
    }

    fun throwIfAnyFailed() {

        if (recorded.isNotEmpty()) {
            throw ShutdownFailedException(failures)
        }
    }
}

// A cancellation exception thrown while this coroutine is still active didn't cancel it: it's the step's own failure, such as a timeout expiring inside it.
private suspend fun Exception.isCancellationOfThisStep() = this is CancellationException && !currentCoroutineContext().isActive

private fun Throwable.withSuppressed(failures: List<FailureToStop>) = apply { failures.forEach { failure -> addSuppressed(failure.cause) } }
