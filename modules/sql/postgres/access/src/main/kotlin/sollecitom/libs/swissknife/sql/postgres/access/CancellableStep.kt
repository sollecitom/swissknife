package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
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
 * Once the task has claimed it, a cancelled caller cancels the step's call, then waits, not cancellable and on [dispatcher], for the step to return, so the connection is never used by two steps at once:
 * about a round trip on a healthy server, up to the socket timeout on an unreachable one.
 * The driver ignores a cancel that comes before the statement is marked running, so the caller asks again every CANCEL_RETRY until the step returns; a cancel can only reach this step's own call.
 * What a step returns after its caller left goes to [abandoned], to release it.
 */
internal suspend fun <RESULT> CoroutineScope.cancellableStep(dispatcher: CoroutineDispatcher, abandoned: (RESULT) -> Unit = {}, work: (StatementRegistry) -> RESULT): RESULT {

    val statements = StatementRegistry()
    val claimed = AtomicBoolean(false)
    val running = async {
        if (!claimed.compareAndSet(false, true)) throw CancellationException("the caller left before the step started")
        work(statements)
    }
    val outcome = CompletableDeferred<RESULT>()
    running.invokeOnCompletion { cause -> if (cause == null) outcome.complete(running.getCompleted()) else outcome.completeExceptionally(cause.asCallerFailure()) }
    try {
        return outcome.await()
    } catch (cancellation: CancellationException) {
        if (claimed.compareAndSet(false, true)) throw cancellation
        withContext(NonCancellable + dispatcher) { running.cancellingUntilDone(statements) }
        if (running.isCompleted && running.getCompletionExceptionOrNull() == null) abandoned(running.getCompleted())
        throw cancellation
    }
}

/**
 * What a task's failure is to its caller: the failure itself, or, for a task cancelled though its caller wasn't, a failure, since a cancellation would be taken by the caller's own coroutine as its own, and swallowed.
 * A refused dispatch is how that happens: the task never runs. A task whose caller already left also ends cancelled, but nobody reads its outcome.
 */
internal fun Throwable.asCallerFailure(): Throwable = if (this is CancellationException) IllegalStateException("the client's dispatcher didn't run the call", this) else this

/** Cancels [statements]' driver call, again every CANCEL_RETRY, until this step returns. */
internal suspend fun Deferred<*>.cancellingUntilDone(statements: StatementRegistry) {

    while (!isCompleted) {
        statements.cancel()
        withTimeoutOrNull(CANCEL_RETRY) { join() }
    }
}

// How long a cancelled caller waits for its step before asking the server again to cancel its call.
private val CANCEL_RETRY = 50.milliseconds
