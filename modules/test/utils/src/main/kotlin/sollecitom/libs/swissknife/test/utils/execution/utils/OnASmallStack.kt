package sollecitom.libs.swissknife.test.utils.execution.utils

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The smallest thread stack a service may run with, in bytes: 512 KiB, the minimum `-Xss` the README states.
 * A request runs on a virtual thread, whose stack can grow only as large as a platform thread's.
 */
const val SMALLEST_SERVICE_STACK_SIZE: Long = 512L * 1024

/**
 * Runs [block] on a platform thread of its own whose stack is [SMALLEST_SERVICE_STACK_SIZE], and returns what it returned or throws what it threw, a fatal failure such as a [StackOverflowError] included, waiting at most [timeout].
 * For a test pinning that reading some input stays within a request thread's stack, on the smallest stack a service runs with rather than this machine's default (2 MiB on macOS, 1 MiB on Linux x86-64).
 * [block] starts on an empty stack, while a request's reader runs beneath the frames Jetty and http4k add: about 20 under a handler (a stack trace from `HttpApi`'s tests: Jetty's thread pool, connection, channel and handler wrappers, then http4k's handler), plus a few for each filter, so a few dozen frames, a few KB, around 1 to 2% of the stack.
 * Each cap's margin must cover them: a cap is set well below the depth at which its reader overflows this stack, not just below it.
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
