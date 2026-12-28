package sollecitom.libs.swissknife.kotlin.extensions.throwables

/**
 * The failure policy for blocking code: runs [block] and returns what it returned, or the failure it threw.
 *
 * It passes on what no caller can handle by rethrowing it: the runtime's own fatal failures ([VirtualMachineError], such as running out of memory, and [LinkageError]).
 * An [InterruptedException] is returned as a failure with the thread's interrupt flag set again, so the code above still sees the interruption.
 * A [java.util.concurrent.CancellationException] is returned as a failure: in blocking code it means a task the block waited on was cancelled, which the caller can handle like any other failure.
 * Unlike a hand-written catch-all that rethrows every [Error], it returns an [AssertionError] or a [NotImplementedError] as a failure.
 * It's for blocking code only, which is why [block] can't suspend: in a coroutine, a cancellation the block threw has to be told apart from the caller being cancelled.
 */
fun <RESULT> catchingFailures(block: () -> RESULT): Result<RESULT> = try {
    Result.success(block())
} catch (failure: Throwable) {
    Result.failure(failure.passedOnIfUnrecoverable())
}

private fun Throwable.passedOnIfUnrecoverable(): Throwable {

    when (this) {
        is VirtualMachineError, is LinkageError -> throw this
        is InterruptedException -> Thread.currentThread().interrupt()
    }
    return this
}
