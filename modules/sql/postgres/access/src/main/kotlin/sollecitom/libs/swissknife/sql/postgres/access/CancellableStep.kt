package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.postgresql.core.BaseConnection
import java.sql.Connection
import java.sql.SQLException
import java.sql.Statement
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import kotlin.coroutines.CoroutineContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

/*
 * How a cancelled caller reaches the driver call its step runs: the statement it registered, or, while a fetch is in flight, its session.
 * The driver marks a statement running only while it executes, so a statement's cancel never reaches a fetch of a cursor it opened; a fetch is cancelled through the session instead.
 * The session's cancel cancels whatever the session runs, which the connection's mutex makes this step's fetch, and only while the fetch is in flight: the server ignores a cancel that reaches an idle session.
 */
internal class StatementRegistry {

    // How to cancel the call this step runs now: its statement, or its session while a fetch is in flight.
    private val canceller = AtomicReference<(() -> Unit)?>()

    /** Registers [statement] as the one this step runs, and returns it. */
    fun <STATEMENT : Statement> register(statement: STATEMENT): STATEMENT = statement.also { canceller.set(it::cancel) }

    /** Runs [fetch], a driver call reading more rows of a cursor on [connection], cancellable through the session while it runs. */
    fun <RESULT> fetching(connection: Connection, fetch: () -> RESULT): RESULT {

        val session = connection.unwrap(BaseConnection::class.java)
        val previous = canceller.getAndSet(session::cancelQuery)
        try {
            return fetch()
        } finally {
            canceller.set(previous)
        }
    }

    /** Asks the server to cancel the driver call this step runs, if it has one. */
    fun cancel() {
        try {
            canceller.get()?.invoke()
        } catch (_: SQLException) {
            // The statement finished or its connection broke: nothing is left to cancel.
        }
    }
}

/*
 * One blocking driver call, run as a task on [tasks], so a cancelled caller can reach it.
 * Every caller holds the connection's mutex while it runs a step, so the call it registers is the only one running on its session.
 * The caller and the task claim the step by one compare-and-set: a caller cancelled before the task starts claims it first, and the task then runs nothing, so no statement runs, or dooms a transaction, for a caller that left.
 * Once the task has claimed it, a cancelled caller cancels the step's call, then waits for the step to return, to the end and on the client's threads, so the connection is never used by two steps at once:
 * about a round trip on a healthy server, up to the socket timeout on an unreachable one.
 * The driver ignores a cancel that comes before the statement is marked running, so the caller asks again every CANCEL_RETRY until the step returns; a cancel can only reach this step's own call.
 * What a step returns after its caller left goes to [abandoned], to release it.
 */
internal suspend fun <RESULT> CoroutineScope.cancellableStep(lastSteps: CoroutineDispatcher, abandoned: (RESULT) -> Unit = {}, work: (StatementRegistry) -> RESULT): RESULT {

    val statements = StatementRegistry()
    val claimed = AtomicBoolean(false)
    val task = clientTask {
        if (!claimed.compareAndSet(false, true)) throw CancellationException("the caller left before the step started")
        work(statements)
    }
    try {
        return task.outcome.await()
    } catch (cancellation: CancellationException) {
        if (claimed.compareAndSet(false, true)) throw cancellation
        toTheEnd(lastSteps) { task.running.cancellingUntilDone(statements) }
        if (task.running.isCompleted && task.running.getCompletionExceptionOrNull() == null) abandoned(task.running.getCompleted())
        throw cancellation
    }
}

/** A task of the client's: the coroutine [running] the work, which a cancelled caller waits for, and its [outcome] as the caller sees it. */
internal class ClientTask<RESULT>(val running: Deferred<RESULT>, val outcome: Deferred<RESULT>)

/*
 * Starts [work] as a task on this scope. Its outcome is what it returned or the failure it threw, except a cancellation, which the caller's own coroutine would take as its own and swallow, so it becomes a failure saying where it came from:
 * a task that never started was refused by the dispatcher; one that started had its cancellation thrown by the work, such as a row parser, or by a lost claim, whose outcome nobody reads.
 */
internal fun <RESULT> CoroutineScope.clientTask(work: () -> RESULT): ClientTask<RESULT> {

    val started = AtomicBoolean(false)
    val running = async {
        started.set(true)
        work()
    }
    val outcome = CompletableDeferred<RESULT>()
    running.invokeOnCompletion { cause ->
        when {
            cause == null -> outcome.complete(running.getCompleted())
            cause !is CancellationException -> outcome.completeExceptionally(cause)
            started.get() -> outcome.completeExceptionally(IllegalStateException("the call's own code threw a cancellation, which isn't its caller's", cause))
            else -> outcome.completeExceptionally(IllegalStateException("the client's dispatcher didn't run the call", cause))
        }
    }
    return ClientTask(running, outcome)
}

/** Runs [work] to its end, not cancellable, on [lastSteps]: what a call's last steps need (commit, rollback, release, closing a cursor, cancelling and waiting for a step, returning an abandoned connection). */
internal suspend fun <RESULT> toTheEnd(lastSteps: CoroutineDispatcher, work: suspend () -> RESULT): RESULT = withContext(NonCancellable + lastSteps) { work() }

/*
 * The client's dispatcher for a call's last steps: its own threads, but a task it refuses, as an executor shut down before the client closes does, runs on Dispatchers.IO instead.
 * kotlinx's own executor dispatcher cancels the job of a task it refuses, which would skip the step, or end it at its next suspension, leaving a transaction open or a connection held;
 * this one hands the task to Dispatchers.IO without cancelling anything. A dispatcher not backed by an executor is used as it is.
 */
internal fun CoroutineDispatcher.withFallbackWhenRefused(): CoroutineDispatcher = when (this) {
    is ExecutorCoroutineDispatcher -> FallingBackDispatcher(executor)
    else -> this
}

private class FallingBackDispatcher(private val executor: Executor) : CoroutineDispatcher() {

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        try {
            executor.execute(block)
        } catch (_: RejectedExecutionException) {
            Dispatchers.IO.dispatch(context, block)
        }
    }
}

/** Cancels [statements]' driver call, again every CANCEL_RETRY, until this step returns. */
internal suspend fun Deferred<*>.cancellingUntilDone(statements: StatementRegistry) {

    while (!isCompleted) {
        statements.cancel()
        withTimeoutOrNull(CANCEL_RETRY) { join() }
    }
}

// How long a cancelled caller waits for its step before asking the server again to cancel its call.
private val CANCEL_RETRY = 50.milliseconds
