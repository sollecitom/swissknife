package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.postgresql.core.TransactionState
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.CommitOutcomeUnknown
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.ConnectionHeldByTransaction
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.ConnectionScopeEnded
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.StatementCancelled
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.TransactionDefinitionConflict
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.TransactionFailed
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.TransactionRolledBack
import sollecitom.libs.swissknife.sql.postgres.access.TransactionDefinition.Access
import sollecitom.libs.swissknife.sql.postgres.access.TransactionDefinition.Isolation
import java.sql.Connection
import java.sql.SQLException

/*
 * One transaction on a held connection. Its operations always run on that connection, whatever coroutine context calls them, each as a step under the connection's mutex.
 * It ends, under the mutex, when it commits or rolls back; a call after that fails with ConnectionScopeEnded.
 */
@OptIn(SqlAccessImplementation::class)
internal class TransactionScope(private val held: HeldConnection, private val definition: TransactionDefinition, private val fetchSize: Int) : SqlTransaction {

    @Volatile var ended = false
        private set

    @Volatile private var began = false
    @Volatile private var rollbackOnly = false
    // Set when a cancelled statement left the transaction aborted on the server: it can only roll back.
    @Volatile private var doomed = false
    // The outer transaction's actual levels, read once, when a joining call asks for an explicit level and this one uses the server's default.
    private var actualIsolation: Isolation? = null
    private var actuallyReadOnly: Boolean? = null

    private val usable: () -> Unit = {
        if (ended) throw ConnectionScopeEnded()
        if (doomed) throw StatementCancelled()
    }

    fun doom() {
        doomed = true
    }

    override fun setRollbackOnly() {
        rollbackOnly = true
    }

    override val isRollbackOnly: Boolean get() = rollbackOnly || doomed

    override fun <ROW> query(sql: String, bindings: List<Pair<String, Any?>>, limit: RowLimit, parse: RowParser<ROW>): Flow<ROW> = flow {
        val call = SqlCall.of(sql, bindings)
        held.step(usable, transaction = this@TransactionScope) { connection, statements -> connection.boundedRead(statements, call, limit, parse, insideATransaction = true) }.forEach { emit(it) }
    }

    override suspend fun update(sql: String, bindings: List<Pair<String, Any?>>): Long {

        val call = SqlCall.of(sql, bindings)
        return held.step(usable, transaction = this) { connection, statements -> connection.update(statements, call) }
    }

    override suspend fun updateEach(sql: String, bindings: List<List<Pair<String, Any?>>>): List<Long> {

        val call = SqlCall.ofEach(sql, bindings)
        return held.step(usable, transaction = this) { connection, statements -> connection.updateEach(statements, call) }
    }

    // Each fetch is its own step, so the mutex is free between fetches, and the collector may run statements in this transaction while it reads.
    override fun <ROW> stream(sql: String, bindings: List<Pair<String, Any?>>, parse: RowParser<ROW>): Flow<ROW> = flow {
        val call = SqlCall.of(sql, bindings)
        val cursor = held.step(usable, transaction = this@TransactionScope, abandoned = Cursor::close) { connection, statements -> Cursor.open(connection, statements, call, fetchSize) }
        try {
            var rowsInFetch = Int.MAX_VALUE
            while (rowsInFetch >= fetchSize) {
                val rows = held.step(usable, transaction = this@TransactionScope) { connection, statements -> cursor.nextFetch(connection, statements, parse) }
                rowsInFetch = rows.size
                rows.forEach { emit(it) }
            }
        } finally {
            withContext(NonCancellable) { held.finalStep { if (!held.ended) cursor.close() } }
        }
    }

    /** Begins this transaction on its connection, unless the connection is gone or already running a transaction, sending the definition's explicit parts. */
    suspend fun begin() = held.step(check = {
        if (held.ended) throw ConnectionScopeEnded()
        if (held.runningTransaction != null) throw ConnectionHeldByTransaction()
    }) { connection, statements ->
        held.runningTransaction = this
        began = true
        connection.autoCommit = false
        definition.setTransactionStatement?.let { sql -> statements.register(connection.createStatement()).use { it.execute(sql) } }
    }

    /** Commits, unless it can only roll back: rolled back and failed when doomed, marked rollback-only, or aborted on the server. Never cancelled midway. */
    suspend fun commit() = held.finalStep { connection ->
        try {
            when {
                doomed -> connection.rollingBack { throw StatementCancelled() }
                rollbackOnly -> connection.rollingBack { throw TransactionRolledBack() }
                held.transactionState() == TransactionState.FAILED -> connection.rollingBack { throw TransactionFailed() }
                else -> try {
                    connection.commit()
                } catch (failure: SQLException) {
                    throw if (failure.isAConnectionFailure()) CommitOutcomeUnknown(failure) else failure
                }
            }
        } finally {
            end(connection)
        }
    }

    /** Rolls back, if it began. Never cancelled midway. */
    suspend fun rollback() {
        if (!began) return
        held.finalStep { connection ->
            try {
                connection.rollback()
            } finally {
                end(connection)
            }
        }
    }

    /** Checks a call joining this transaction asks for no more than it gives: a level no higher, and no explicit read-write inside a read-only transaction; [Access.ReadWriteUnlessJoining] joins whatever the access. */
    suspend fun joinedBy(asked: TransactionDefinition) {

        if (ended) throw ConnectionScopeEnded()
        if (asked.isolation != Isolation.ServerDefault) {
            val given = definition.isolation.takeUnless { it == Isolation.ServerDefault } ?: actualIsolation()
            if (asked.isolation.rank > given.rank) throw TransactionDefinitionConflict(asked, given = "$given")
        }
        if (asked.access == Access.ReadWrite) {
            val readOnly = when (definition.access) {
                Access.ReadOnly -> true
                Access.ReadWrite, Access.ReadWriteUnlessJoining -> false
                Access.ServerDefault -> actuallyReadOnly()
            }
            if (readOnly) throw TransactionDefinitionConflict(asked, given = "read-only")
        }
    }

    private suspend fun actualIsolation(): Isolation = actualIsolation ?: show("transaction_isolation").let { level -> Isolation.entries.single { it.sql.equals(level, ignoreCase = true) } }.also { actualIsolation = it }

    private suspend fun actuallyReadOnly(): Boolean = actuallyReadOnly ?: (show("transaction_read_only") == "on").also { actuallyReadOnly = it }

    private suspend fun show(setting: String): String = held.step(usable, transaction = this) { connection, statements -> statements.register(connection.createStatement()).use { statement -> statement.executeQuery("SHOW $setting").use { it.next(); it.getString(1) } } }

    // Called under the mutex as the transaction ends: autocommit is back for a connection that `withConnection` still holds, and its scope may run calls again.
    private fun end(connection: Connection) {
        ended = true
        try {
            connection.autoCommit = true
        } catch (_: SQLException) {
            // A broken connection goes back to the pool, which evicts it.
        }
        if (held.runningTransaction === this) held.runningTransaction = null
    }

    private inline fun Connection.rollingBack(fail: () -> Nothing): Nothing {
        try {
            rollback()
        } catch (_: SQLException) {
            // A connection broken mid-rollback leaves the server to roll back as the session ends.
        }
        fail()
    }

    // The driver reports a failed or lost connection with SQL state class 08.
    private fun SQLException.isAConnectionFailure() = sqlState?.startsWith("08") == true
}
