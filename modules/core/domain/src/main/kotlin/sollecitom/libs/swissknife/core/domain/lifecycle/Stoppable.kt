package sollecitom.libs.swissknife.core.domain.lifecycle

import kotlinx.coroutines.runBlocking
import sollecitom.libs.swissknife.kotlin.extensions.runtime.addShutdownHook
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.extensions.logger

/** A component with an async lifecycle stop phase. */
interface Stoppable {

    suspend fun stop() {}
}

/** Stops this component as a step of the shutdown in progress, logging under the component's own name, the same logger its own `companion object : Loggable()` uses. */
context(shutdown: ShutdownScope)
suspend fun Stoppable.shutdown() = shutdown.stopping(this) { stop() }

/** Stops this component blocking the current thread. A failure to stop is thrown, as from [Stoppable.stop]. */
fun Stoppable.stopBlocking() {

    runBlocking { stop() }
}

/**
 * Registers a JVM shutdown hook that calls [stop] on this component, logging under the component's own name that the hook ran. Returns the receiver for chaining.
 * An exception thrown while stopping is logged there too, instead of escaping the hook, as nothing could handle it while the JVM shuts down.
 */
fun <COMPONENT : Stoppable> COMPONENT.stopOnJvmShutdown(): COMPONENT = apply {
    Runtime.getRuntime().addShutdownHook {
        logger.info { "JVM graceful shutdown hook invoked by the orchestrator" }
        suspendCatchingFailures { stop() }.exceptionsOnly().onFailure { failure -> logger.error(error = failure) { "Failed to stop" } }
    }
}
