package sollecitom.libs.swissknife.test.utils.execution.utils

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Runs [block] on a virtual thread of its own, as an HTTP request's handler runs, and returns what it returned or throws what it threw, a fatal failure such as a [StackOverflowError] included, waiting at most [timeout].
 * For a test pinning that reading some input stays within a request thread's stack.
 */
fun <RESULT> onAVirtualThread(timeout: Duration = 30.seconds, block: () -> RESULT): RESULT {

    val task = FutureTask(block)
    val _ = Thread.ofVirtual().start(task)
    return try {
        task.get(timeout.inWholeMilliseconds, MILLISECONDS)
    } catch (failed: ExecutionException) {
        throw failed.cause ?: failed
    }
}
