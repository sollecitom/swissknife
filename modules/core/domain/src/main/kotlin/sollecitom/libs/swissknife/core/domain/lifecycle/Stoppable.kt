package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.kotlin.extensions.runtime.addShutdownHook
import sollecitom.libs.swissknife.logger.core.loggable.LoggableType
import kotlinx.coroutines.runBlocking

/** A component with an async lifecycle stop phase. Code acting on it logs under the component's own name. */
interface Stoppable : LoggableType {

    suspend fun stop() {}
}

/**
 * Stops this component, logging under its own name that it's stopping, then that it stopped or failed to stop.
 * A failure to stop is logged and swallowed, so whatever stops next still stops; cancellation is rethrown.
 */
suspend fun Stoppable.shutdown() = logger.logShutdown { stop() }

/** Stops this component blocking the current thread. */
fun Stoppable.stopBlocking() {

    runBlocking { stop() }
}

/** Registers a JVM shutdown hook that calls [stop] on this component. Returns the receiver for chaining. */
fun <S : Stoppable> S.stopOnJvmShutdown(): S = apply {
    Runtime.getRuntime().addShutdownHook {
        logger.info { "JVM graceful shutdown hook invoked by the orchestrator" }
        stop()
    }
}
