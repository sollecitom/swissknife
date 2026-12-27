package sollecitom.libs.swissknife.core.domain.lifecycle

import kotlinx.coroutines.runBlocking
import sollecitom.libs.swissknife.logger.core.loggable.LoggableType

/** A component with an async lifecycle start phase. Code acting on it logs under the component's own name. */
interface Startable : LoggableType {

    suspend fun start() {}
}

/** Starts this component blocking the current thread. */
fun Startable.startBlocking() {

    runBlocking { start() }
}
