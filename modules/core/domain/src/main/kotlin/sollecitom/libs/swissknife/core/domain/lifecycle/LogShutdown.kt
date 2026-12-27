package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.logger.core.Logger
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [stop] for a component, logging under this logger that the component is stopping, then that it stopped or failed to stop.
 * A failure to stop is logged and swallowed, so whatever stops next still stops; cancellation is rethrown.
 * It's for components that aren't [Stoppable], such as third-party clients: a [Stoppable] uses [Stoppable.shutdown].
 */
suspend fun Logger.logShutdown(stop: suspend () -> Unit) {

    info { "Stopping" }
    try {
        stop()
        info { "Stopped" }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        error(error = failure) { "Failed to stop" }
    }
}
