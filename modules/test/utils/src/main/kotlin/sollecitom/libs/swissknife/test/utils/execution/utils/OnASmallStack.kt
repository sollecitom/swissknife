package sollecitom.libs.swissknife.test.utils.execution.utils

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The smallest thread stack a service may run with, in bytes: 512 KiB, the minimum `-Xss` the README states.
 * A request runs on a virtual thread, whose stack can grow only as large as a platform thread's, so a reader that fits in this fits on any service's request thread.
 */
const val SMALLEST_SERVICE_STACK_SIZE: Long = 512L * 1024

/**
 * Runs [block] on a platform thread of its own whose stack is [SMALLEST_SERVICE_STACK_SIZE], and returns what it returned or throws what it threw, a fatal failure such as a [StackOverflowError] included, waiting at most [timeout].
 * For a test pinning that reading some input stays within a request thread's stack, on the smallest stack a service runs with rather than this machine's default (2 MiB on macOS, 1 MiB on Linux x86-64).
 */
fun <RESULT> onASmallStack(timeout: Duration = 30.seconds, block: () -> RESULT): RESULT {

    val task = FutureTask(block)
    val _ = Thread.ofPlatform().name("small-stack").stackSize(SMALLEST_SERVICE_STACK_SIZE).start(task)
    return try {
        task.get(timeout.inWholeMilliseconds, MILLISECONDS)
    } catch (failed: ExecutionException) {
        throw failed.cause ?: failed
    }
}
