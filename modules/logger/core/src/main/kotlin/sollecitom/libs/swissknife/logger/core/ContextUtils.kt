package sollecitom.libs.swissknife.logger.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.slf4j.MDCContext
import kotlinx.coroutines.withContext
import org.slf4j.MDC

suspend fun <RESULT> withCoroutineLoggingContext(map: Map<String, String>, body: suspend CoroutineScope.() -> RESULT): RESULT = withContext(MDCContext(map)) {
    body()
}

/** Runs the blocking [body] with [map] added to the current thread's logging context, restoring the previous context afterwards. */
fun <RESULT> withThreadLoggingContext(map: Map<String, String>, body: () -> RESULT): RESULT {

    val previous: Map<String, String>? = MDC.getCopyOfContextMap()
    MDC.setContextMap(previous.orEmpty() + map)
    try {
        return body()
    } finally {
        if (previous == null) MDC.clear() else MDC.setContextMap(previous)
    }
}
