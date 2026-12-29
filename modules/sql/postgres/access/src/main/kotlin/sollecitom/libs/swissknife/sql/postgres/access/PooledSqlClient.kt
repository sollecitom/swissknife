package sollecitom.libs.swissknife.sql.postgres.access

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import com.zaxxer.hikari.pool.HikariPool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.ConnectionHeldByTransaction
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.ConnectionNotAcquired
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.ConnectionScopeEnded
import sollecitom.libs.swissknife.sql.postgres.access.SqlAccessFailure.SqlClientClosed
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumLifetime
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.TransactionIdleTimeout
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection.NetworkTimeoutOnceOpen
import java.sql.Connection
import java.sql.SQLTransientConnectionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/*
 * The client: a HikariCP pool, its blocking calls run as tasks on the client's dispatcher, so a cancelled caller can reach them, and pool acquisition is never interrupted.
 * A call outside any scope is one hop: its task owns its connection from acquisition to release. A call inside a scope uses the scope's held connection.
 * Scopes are found through a coroutine context key of this client's own, so another client's calls never use them.
 */
@OptIn(SqlAccessImplementation::class)
internal class PooledSqlClient private constructor(private val pool: HikariDataSource, private val settings: SqlClientSettings, private val dispatcher: CoroutineDispatcher, private val description: String) : SqlClient {

    private val tasks = CoroutineScope(SupervisorJob() + dispatcher)
    private val scopeKey = ScopeKey()
    private val warmingUp = AtomicBoolean(false)
    @Volatile private var closed = false

    override fun <ROW> query(sql: String, bindings: List<Pair<String, Any?>>, limit: RowLimit, parse: RowParser<ROW>): Flow<ROW> = flow {
        val call = SqlCall.of(sql, bindings)
        val rows = when (val target = target()) {
            Target.OneHop -> oneHop { connection, statements -> connection.boundedRead(statements, call, limit, parse, insideATransaction = false) }
            is Target.Held -> target.held.step(target.held.usable()) { connection, statements -> connection.boundedRead(statements, call, limit, parse, insideATransaction = false) }
            is Target.InTransaction -> return@flow emitAll(target.transaction.query(sql, bindings, limit, parse))
        }
        rows.forEach { emit(it) }
    }

    override suspend fun update(sql: String, bindings: List<Pair<String, Any?>>): Long {

        val call = SqlCall.of(sql, bindings)
        return when (val target = target()) {
            Target.OneHop -> oneHop { connection, statements -> connection.update(statements, call) }
            is Target.Held -> target.held.step(target.held.usable()) { connection, statements -> connection.update(statements, call) }
            is Target.InTransaction -> target.transaction.update(sql, bindings)
        }
    }

    override suspend fun updateEach(sql: String, bindings: List<List<Pair<String, Any?>>>): List<Long> {

        val call = SqlCall.ofEach(sql, bindings)
        return when (val target = target()) {
            Target.OneHop -> oneHop { connection, statements -> connection.updateEach(statements, call) }
            is Target.Held -> target.held.step(target.held.usable()) { connection, statements -> connection.updateEach(statements, call) }
            is Target.InTransaction -> target.transaction.updateEach(sql, bindings)
        }
    }

    override suspend fun <RESULT> inTransaction(definition: TransactionDefinition, action: suspend SqlTransaction.() -> RESULT): RESULT {

        ensureOpen()
        val scopes = currentCoroutineContext()[scopeKey]
        scopes?.transaction?.let { outer ->
            outer.joinedBy(definition)
            return outer.action()
        }
        if (scopes != null) return transaction(scopes.held, definition, action)
        // No suspension between acquiring and the try, so the connection is always released.
        val held = acquire()
        try {
            return transaction(held, definition, action)
        } finally {
            held.release()
        }
    }

    override suspend fun <RESULT> withConnection(action: suspend () -> RESULT): RESULT {

        ensureOpen()
        if (currentCoroutineContext()[scopeKey] != null) return action()
        val held = acquire()
        try {
            return withContext(Scopes(scopeKey, held, transaction = null)) { action() }
        } finally {
            held.release()
        }
    }

    override fun close() {
        closed = true
        pool.close()
    }

    override fun toString() = description

    private suspend fun <RESULT> transaction(held: HeldConnection, definition: TransactionDefinition, action: suspend SqlTransaction.() -> RESULT): RESULT {

        val transaction = TransactionScope(held, definition, settings.fetchSize)
        val result = try {
            transaction.begin()
            withContext(Scopes(scopeKey, held, transaction)) { transaction.action() }
        } catch (failure: Throwable) {
            // A failing rollback never replaces what ended the action, the caller's exception or its cancellation.
            try {
                transaction.rollback()
            } catch (rollbackFailure: Throwable) {
                failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
        transaction.commit()
        return result
    }

    private suspend fun target(): Target {

        ensureOpen()
        val scopes = currentCoroutineContext()[scopeKey] ?: return Target.OneHop
        return scopes.transaction?.let(Target::InTransaction) ?: Target.Held(scopes.held)
    }

    private fun HeldConnection.usable(): () -> Unit = {
        if (ended) throw ConnectionScopeEnded()
        if (runningTransaction != null) throw ConnectionHeldByTransaction()
    }

    /*
     * One hop: a task acquires a connection, runs [work] on it and releases it, whatever its caller does. The caller and the task decide who owns the outcome by one compare-and-set:
     * a caller leaving while the task acquires marks it abandoned, and the task returns the connection to the pool as soon as it gets it, running nothing;
     * once the task marks itself running, a cancelled caller cancels its statement and waits for the task, which releases the connection.
     */
    private suspend fun <RESULT> oneHop(work: (Connection, StatementRegistry) -> RESULT): RESULT {

        startWarmUpIfNeeded()
        val state = AtomicReference(OneHop.Acquiring)
        val acquired = CompletableDeferred<Unit>()
        val statements = StatementRegistry()
        val running = tasks.async {
            val connection = try {
                pool.connection
            } catch (failure: Throwable) {
                acquired.completeExceptionally(failure)
                throw failure
            }
            if (!state.compareAndSet(OneHop.Acquiring, OneHop.Running)) {
                connection.close()
                throw CancellationException("the caller left before a connection was acquired")
            }
            acquired.complete(Unit)
            connection.use { work(it, statements) }
        }
        // A task that ends before acquiring, even one the dispatcher refused and never ran, fails the wait for its connection, so the caller never waits for ever.
        // A task cancelled that way fails the caller as a failure, not a cancellation, which the caller's own coroutine would take as its own and swallow.
        running.invokeOnCompletion { cause -> if (cause != null) acquired.completeExceptionally(cause.asCallerFailure()) }
        try {
            if (!acquiredInTime(acquired) && state.compareAndSet(OneHop.Acquiring, OneHop.Abandoned)) throw ConnectionNotAcquired(poolState())
            return running.await()
        } catch (cancellation: CancellationException) {
            if (state.compareAndSet(OneHop.Acquiring, OneHop.Abandoned)) throw cancellation
            withContext(NonCancellable + dispatcher) { running.cancellingUntilDone(statements) }
            throw cancellation
        }
    }

    // A connection for a scope, handed over through the slot: a caller leaving, or past its deadline, abandons it, and whichever side sees the other's value releases the connection.
    private suspend fun acquire(): HeldConnection {

        startWarmUpIfNeeded()
        val slot = HandOver<Connection>()
        val acquiring = tasks.async {
            val connection = pool.connection
            if (!slot.put(connection)) connection.close()
        }
        // As for a one-hop call: a task the dispatcher refuses fails the caller, rather than looking like its cancellation.
        val acquired = CompletableDeferred<Unit>()
        acquiring.invokeOnCompletion { cause -> if (cause == null) acquired.complete(Unit) else acquired.completeExceptionally(cause.asCallerFailure()) }
        try {
            val connection = if (acquiredInTime(acquired)) slot.take() else slot.abandon() ?: throw ConnectionNotAcquired(poolState())
            return HeldConnection(connection, tasks, dispatcher)
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable + dispatcher) { slot.abandon()?.close() }
            throw cancellation
        }
    }

    // Whether [acquisition] finished within the acquire timeout. Under the pool's floor the client's own deadline ends the wait; at or above it, the pool's timeout alone does, failing the acquisition.
    private suspend fun acquiredInTime(acquisition: Deferred<*>): Boolean = try {
        if (settings.poolAcquireTimeout < POOL_MINIMUM_CONNECTION_TIMEOUT) withTimeoutOrNull(settings.poolAcquireTimeout) { acquisition.await() } != null else true.also { acquisition.await() }
    } catch (failure: SQLTransientConnectionException) {
        throw ConnectionNotAcquired(failure.message ?: poolState(), failure.cause)
    }

    private fun poolState(): String = pool.hikariPoolMXBean.let { "request timed out after ${settings.poolAcquireTimeout} (total=${it.totalConnections}, active=${it.activeConnections}, idle=${it.idleConnections}, waiting=${it.threadsAwaitingConnection})" }

    /*
     * Today's warm-up rule: when an acquisition finds no idle connection, and the one it opens leaves fewer than max(minimum idle, initial size) open, the pool opens the missing ones.
     * The warm-up holds no connection. It raises the pool's minimum idle to that target and queues one HikariCP connection opener per missing connection, before the acquisition's own wait:
     * HikariCP opens them one at a time, each only while fewer than the minimum are idle, lending each new or returned connection to whoever waits first, so the acquisition takes the first.
     * HikariCP queues openers itself only for waiting callers and on its housekeeping pass, every 30s, so the warm-up queues them; only the warm-up tests guard that hook, and the update flow moves HikariCP's version on its own.
     * The warm-up puts the configured minimum idle back once the pool holds the target, or after the login timeout, so a pool that can't grow (a connection limit, failing logins) stops trying while callers share what it has.
     */
    private fun startWarmUpIfNeeded() {

        val target = maxOf(settings.poolMinimumIdle, settings.effectivePoolInitialSize)
        val state = pool.hikariPoolMXBean as? HikariPool ?: return
        if (state.idleConnections > 0 || state.totalConnections + 1 >= target || !warmingUp.compareAndSet(false, true)) return
        pool.hikariConfigMXBean.minimumIdle = target
        // addBagItem is HikariCP's own hook for queueing an opener, public on its pool class but undocumented; only the warm-up tests catch an upgrade that changes what it does.
        repeat(target - state.totalConnections) { state.addBagItem(Int.MAX_VALUE) }
        tasks.launch {
            try {
                val deadline = TimeSource.Monotonic.markNow() + settings.connection.loginTimeout
                while (!closed && state.totalConnections < target && deadline.hasNotPassedNow()) delay(WARM_UP_CHECK_INTERVAL)
            } finally {
                pool.hikariConfigMXBean.minimumIdle = settings.poolMinimumIdle
                warmingUp.set(false)
            }
        }
    }

    private fun ensureOpen() {
        if (closed) throw SqlClientClosed()
    }

    private enum class OneHop { Acquiring, Running, Abandoned }

    private sealed interface Target {
        data object OneHop : Target
        class Held(val held: HeldConnection) : Target
        class InTransaction(val transaction: TransactionScope) : Target
    }

    // A key per client, so a scope is found only by its own client's calls.
    private class ScopeKey : CoroutineContext.Key<Scopes>

    // The connection a coroutine's scope holds, and the transaction it's in, if any.
    private class Scopes(key: ScopeKey, val held: HeldConnection, val transaction: TransactionScope?) : AbstractCoroutineContextElement(key)

    companion object {

        // HikariCP waits at least this long for a connection, whatever its timeout says.
        private val POOL_MINIMUM_CONNECTION_TIMEOUT = 250.milliseconds

        // How often the warm-up checks whether the pool holds its target yet.
        private val WARM_UP_CHECK_INTERVAL = 10.milliseconds

        /** A client of [connection], within [settings], named [applicationName], running its blocking calls on [dispatcher]. The pool opens nothing until first used. */
        fun of(connection: ResolvedPostgresConnection, settings: SqlClientSettings, applicationName: Name, dispatcher: CoroutineDispatcher): PooledSqlClient {

            val config = HikariConfig().apply {
                dataSource = connection.dataSource(NetworkTimeoutOnceOpen.Bounded.of(settings.effectiveSocketTimeout), pinnedProperties = mapOf("logServerErrorDetail" to "false"))
                poolName = applicationName.value
                maximumPoolSize = settings.effectivePoolMaximumSize
                minimumIdle = settings.poolMinimumIdle
                connectionTimeout = maxOf(settings.poolAcquireTimeout, POOL_MINIMUM_CONNECTION_TIMEOUT).inWholeMilliseconds
                idleTimeout = settings.poolIdleTimeout.inWholeMilliseconds
                maxLifetime = when (val lifetime = settings.poolMaximumLifetime) {
                    PoolMaximumLifetime.Unlimited -> 0
                    is PoolMaximumLifetime.Limited -> lifetime.duration.inWholeMilliseconds
                }
                keepaliveTime = 0
                initializationFailTimeout = -1
                connectionInitSql = sessionSettings(settings).joinToString(separator = "; ")
            }
            return PooledSqlClient(HikariDataSource(config), settings, dispatcher, description = "SQL client of ${connection.location}, $settings")
        }

        // What the client sets on each new connection: the statement timeout, and the transaction idle timeout unless the server's own is wanted.
        private fun sessionSettings(settings: SqlClientSettings): List<String> = listOfNotNull(
            "SET statement_timeout = ${settings.statementTimeout.inWholeMilliseconds}",
            when (val idle = settings.transactionIdleTimeout) {
                TransactionIdleTimeout.ServerDefault -> null
                TransactionIdleTimeout.Off -> "SET idle_in_transaction_session_timeout = 0"
                is TransactionIdleTimeout.Limited -> "SET idle_in_transaction_session_timeout = ${idle.duration.inWholeMilliseconds}"
            },
        )
    }
}
