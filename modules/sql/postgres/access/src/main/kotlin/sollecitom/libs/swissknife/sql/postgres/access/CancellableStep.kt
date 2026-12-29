package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.sql.SQLException
import java.sql.Statement
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

/** The statement a step runs, registered as soon as it's created, so a cancelled caller can cancel it. */
internal class StatementRegistry {

    private val current = AtomicReference<Statement?>()

    /** Registers [statement] as the one this step runs, and returns it. */
    fun <STATEMENT : Statement> register(statement: STATEMENT): STATEMENT = statement.also(current::set)

    /** Asks the server to cancel the statement this step runs, if it has one. */
    fun cancel() {
        try {
            current.get()?.cancel()
        } catch (_: SQLException) {
            // The statement finished or its connection broke: nothing is left to cancel.
        }
    }
}

/*
 * One blocking driver call, run as a task on [tasks], so a cancelled caller can reach it.
 * Every caller holds the connection's mutex while it runs a step, so the statement it registers is the only one running on its session:
 * the driver marks a statement running before taking its own lock, and its cancel cancels whatever the session runs.
 * A cancelled caller cancels the step's statement, then waits, not cancellable, for the step to return, so the connection is never used by two steps at once:
 * about a round trip on a healthy server, up to the socket timeout on an unreachable one.
 * The driver ignores a cancel that comes before the statement is marked running, so the caller asks again every CANCEL_RETRY until the step returns; a cancel can only reach this step's own statement.
 * What a step returns after its caller left goes to [abandoned], to release it.
 */
internal suspend fun <RESULT> CoroutineScope.cancellableStep(abandoned: (RESULT) -> Unit = {}, work: (StatementRegistry) -> RESULT): RESULT {

    val statements = StatementRegistry()
    val running = async { work(statements) }
    try {
        return running.await()
    } catch (cancellation: CancellationException) {
        withContext(NonCancellable) { running.cancellingUntilDone(statements) }
        if (running.isCompleted && running.getCompletionExceptionOrNull() == null) abandoned(running.getCompleted())
        throw cancellation
    }
}

/** Cancels [statements]' statement, again every CANCEL_RETRY, until this step returns. */
internal suspend fun Deferred<*>.cancellingUntilDone(statements: StatementRegistry) {

    while (!isCompleted) {
        statements.cancel()
        withTimeoutOrNull(CANCEL_RETRY) { join() }
    }
}

// How long a cancelled caller waits for its step before asking the server again to cancel the statement.
private val CANCEL_RETRY = 50.milliseconds
