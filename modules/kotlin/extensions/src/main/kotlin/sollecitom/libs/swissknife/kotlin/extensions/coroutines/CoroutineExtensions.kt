package sollecitom.libs.swissknife.kotlin.extensions.coroutines

import kotlinx.coroutines.*
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration

/** Launches a coroutine that runs [action] periodically with an optional initial [delay] and subsequent [period]. */
inline fun CoroutineScope.schedulePeriodic(context: CoroutineContext = EmptyCoroutineContext, start: CoroutineStart = CoroutineStart.DEFAULT, delay: Duration = Duration.ZERO, period: Duration, crossinline action: suspend () -> Unit): Job {

    return launch(context = context, start = start) {
        delay(delay)
        while (true) {
            action()
            delay(period)
        }
    }
}

/** Runs [block] to completion even if the caller is cancelled, for work that must finish once started, such as releasing resources on shutdown. */
suspend fun <RESULT> nonCancellable(block: suspend CoroutineScope.() -> RESULT): RESULT = withContext(NonCancellable, block)
