package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.postgresql.core.BaseConnection
import org.postgresql.core.TransactionState
import java.sql.Connection

/*
 * A connection a scope holds: a transaction, or `withConnection`.
 * Its mutex makes every driver call on it (statement, fetch, commit, rollback) run alone, so a cancel reaches only the statement it was meant for.
 * Its ended flag is set under the mutex when the scope ends, and every call checks it under the mutex, so a coroutine that inherited the scope can't use the connection after it's released.
 */
internal class HeldConnection(val connection: Connection, private val tasks: CoroutineScope, private val lastSteps: CoroutineDispatcher) {

    private val mutex = Mutex()

    /** Set under the mutex when the scope holding the connection ends. */
    @Volatile var ended = false
        private set

    /** The transaction running on this connection, inside the `withConnection` scope holding it, set and cleared under the mutex. */
    @Volatile var runningTransaction: TransactionScope? = null

    /**
     * Runs [work] on this connection as one cancellable step, alone, after [check] passes under the mutex.
     * A cancellation inside [transaction] that leaves it aborted on the server dooms it; one that left it usable doesn't, such as a statement that finished before the cancel landed.
     */
    suspend fun <RESULT> step(check: () -> Unit, transaction: TransactionScope? = null, abandoned: (RESULT) -> Unit = {}, work: (Connection, StatementRegistry) -> RESULT): RESULT = mutex.withLock {
        check()
        try {
            tasks.cancellableStep(lastSteps, abandoned) { statements -> work(connection, statements) }
        } catch (cancellation: CancellationException) {
            if (transaction != null && transactionState() == TransactionState.FAILED) transaction.doom()
            throw cancellation
        }
    }

    /** Runs [work] alone on this connection, to its end, on [lastSteps], the client's threads or Dispatchers.IO should they refuse it: for the steps that end a scope. */
    suspend fun <RESULT> finalStep(work: (Connection) -> RESULT): RESULT = withContext(NonCancellable) { mutex.withLock { toTheEnd(lastSteps) { work(connection) } } }

    /** Ends the scope holding this connection, after any step in flight, and returns the connection to the pool. */
    suspend fun release() = finalStep { connection ->
        ended = true
        connection.close()
    }

    /** The server's state of this connection's transaction, as the driver last heard it, with no round trip. */
    fun transactionState(): TransactionState = connection.unwrap(BaseConnection::class.java).transactionState
}
