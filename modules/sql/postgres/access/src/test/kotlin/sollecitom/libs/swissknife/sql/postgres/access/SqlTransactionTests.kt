package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import assertk.assertThat
import assertk.assertions.isFailure
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.prop
import assertk.assertions.single
import assertk.assertions.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.access.TransactionDefinition.Access
import sollecitom.libs.swissknife.sql.postgres.access.TransactionDefinition.Isolation
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicInteger

@TestInstance(PER_CLASS)
class SqlTransactionTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val client = postgres.newSqlClient(Name("sql-transaction-tests"), settings = SqlClientSettings(fetchSize = 2))
    private val other = postgres.newSqlClient(Name("sql-transaction-tests-other"))
    private val serializableByDefault = postgres.newSqlClient(Name("sql-transaction-tests-serializable"), options = serializableRole())
    private val readOnlyByDefault = postgres.newSqlClient(Name("sql-transaction-tests-read-only"), options = readOnlyRole())
    private val names = AtomicInteger()

    @Test
    fun `committing a transaction after a failed statement it caught`() = test {

        val table = table()
        client.update("INSERT INTO $table VALUES (1)")

        val attempt = suspendCatchingFailures {
            client.inTransaction {
                update("INSERT INTO $table VALUES (2)")
                suspendCatchingFailures { update("INSERT INTO $table VALUES (1)") }
            }
        }

        assertThat(attempt).failedThrowing<SqlAccessFailure.TransactionFailed>()
        assertThat(rowsOf(table)).containsExactly(1)
    }

    @Test
    fun `writing through a second client inside the first client's transaction, which rolls back`() = test {

        val table = table()

        val attempt = suspendCatchingFailures {
            client.inTransaction {
                other.update("INSERT INTO $table VALUES (1)")
                update("INSERT INTO $table VALUES (2)")
                error("rolling back")
            }
        }

        assertThat(attempt).isFailure()
        assertThat(rowsOf(table)).containsExactly(1)
    }

    @Test
    fun `using a transaction from a coroutine outside its context`() = test {

        val table = table()

        val attempt = suspendCatchingFailures {
            client.inTransaction {
                val transaction = this
                CoroutineScope(Dispatchers.Default).async { transaction.update("INSERT INTO $table VALUES (1)") }.await()
                error("rolling back")
            }
        }

        assertThat(attempt).isFailure()
        assertThat(rowsOf(table)).containsExactly()
    }

    @Test
    fun `beginning transactions as a role whose default isolation is serializable`() = test {

        val serverDefault = serializableByDefault.inTransaction { show("transaction_isolation") }
        val readCommitted = serializableByDefault.inTransaction(TransactionDefinition(Isolation.ReadCommitted, Access.ServerDefault)) { show("transaction_isolation") }
        val snapshot = serializableByDefault.inTransaction(TransactionDefinition.snapshotRead) { show("transaction_isolation") to show("transaction_read_only") }

        assertThat(serverDefault).isEqualTo("serializable")
        assertThat(readCommitted).isEqualTo("read committed")
        assertThat(snapshot).isEqualTo("repeatable read" to "on")
    }

    @Test
    fun `joining transactions with definitions that ask for no more than they're given`() = test {

        val table = table()

        val read = client.inTransaction(TransactionDefinition(Isolation.ReadCommitted, Access.ReadWrite)) {
            update("INSERT INTO $table VALUES (1)")
            client.inTransaction(TransactionDefinition(Isolation.ReadCommitted, Access.ReadOnly)) { query("SELECT n FROM $table", emptyList(), RowLimit.of(10)) { it.getValue<Int>("n") }.toList() }
        }
        val serializableInServerDefault = suspendCatchingFailures { serializableByDefault.inTransaction { serializableByDefault.inTransaction(TransactionDefinition(Isolation.Serializable, Access.ServerDefault)) { } } }

        assertThat(read).containsExactly(1)
        assertThat(serializableInServerDefault).isSuccess()
    }

    @Test
    fun `attempting to join transactions with definitions that ask for more than they're given`() = test {

        val higherIsolation = suspendCatchingFailures { client.inTransaction(TransactionDefinition(Isolation.ReadCommitted, Access.ServerDefault)) { client.inTransaction(TransactionDefinition(Isolation.Serializable, Access.ServerDefault)) { } } }
        val writeInReadOnly = suspendCatchingFailures { client.inTransaction(TransactionDefinition(Isolation.ServerDefault, Access.ReadOnly)) { client.inTransaction(TransactionDefinition.readWrite) { } } }
        val serializableInReadCommittedDefault = suspendCatchingFailures { client.inTransaction { client.inTransaction(TransactionDefinition(Isolation.Serializable, Access.ServerDefault)) { } } }

        listOf(higherIsolation, writeInReadOnly, serializableInReadCommittedDefault).forEach { assertThat(it).failedThrowing<SqlAccessFailure.TransactionDefinitionConflict>() }
    }

    // The default joins whatever the outer transaction's access, as Spring did, so a read-only transaction's inner calls that only read still work.
    @Test
    fun `joining a read-only transaction with a default call that only reads`() = test {

        val readOnly = client.inTransaction(TransactionDefinition.snapshotRead) { client.inTransaction { show("transaction_read_only") } }

        assertThat(readOnly).isEqualTo("on")
    }

    @Test
    fun `attempting to join a read-only transaction with an explicit read-write call`() = test {

        val attempt = suspendCatchingFailures { client.inTransaction(TransactionDefinition.snapshotRead) { client.inTransaction(TransactionDefinition.readWrite) { } } }

        assertThat(attempt).failedThrowing<SqlAccessFailure.TransactionDefinitionConflict>()
    }

    // As the R2DBC client's BEGIN READ WRITE did, whatever the role's default.
    @Test
    fun `beginning a default transaction as a role whose default is read-only`() = test {

        val readOnly = readOnlyByDefault.inTransaction { show("transaction_read_only") }

        assertThat(readOnly).isEqualTo("off")
    }

    // A rollback that fails, here over a connection cut after the action failed, never replaces the action's own failure.
    @Test
    fun `rolling back over a connection that broke after the action failed`() = test {

        postgres.relay().use { relay ->
            postgres.newSqlClient(Name("sql-transaction-tests-broken"), options = postgres.optionsThrough(relay)).use { broken ->
                val attempt = suspendCatchingFailures {
                    broken.inTransaction {
                        update("SELECT 1")
                        relay.cutConnections()
                        throw IllegalStateException("the action fails")
                    }
                }

                val failure = assertThat(attempt).failedThrowing<IllegalStateException>()
                failure.prop(Throwable::message).isEqualTo("the action fails")
                failure.transform { it.suppressed.toList() }.single().isInstanceOf<SQLException>()
            }
        }
    }

    @Test
    fun `catching what a joined transaction throws`() = test {

        val table = table()

        client.inTransaction {
            val inner = suspendCatchingFailures { client.inTransaction { update("INSERT INTO $table VALUES (1)"); error("the inner call fails") } }
            assertThat(inner).isFailure()
            update("INSERT INTO $table VALUES (2)")
        }

        assertThat(rowsOf(table)).containsExactly(1, 2)
    }

    @Test
    fun `marking a joined transaction rollback-only`() = test {

        val table = table()

        val attempt = suspendCatchingFailures {
            client.inTransaction {
                client.inTransaction { update("INSERT INTO $table VALUES (1)"); setRollbackOnly() }
                update("INSERT INTO $table VALUES (2)")
            }
        }

        assertThat(attempt).failedThrowing<SqlAccessFailure.TransactionRolledBack>()
        assertThat(rowsOf(table)).containsExactly()
    }

    @Test
    fun `writing through a held connection while a transaction inside it runs`() = test {

        val table = table()
        val transactionStarted = CompletableDeferred<Unit>()
        val siblingTried = CompletableDeferred<Unit>()
        var sibling: Result<Long>? = null

        client.withConnection {
            // A sibling started inside the scope, so it calls through the held connection.
            coroutineScope {
                launch {
                    transactionStarted.await()
                    sibling = suspendCatchingFailures { client.update("INSERT INTO $table VALUES (1)") }
                    siblingTried.complete(Unit)
                }
                client.inTransaction {
                    update("INSERT INTO $table VALUES (2)")
                    transactionStarted.complete(Unit)
                    siblingTried.await()
                }
            }
            client.update("INSERT INTO $table VALUES (3)")
            // Autocommit is back: another client sees the write while this scope still holds the connection.
            assertThat(other.query("SELECT count(*) AS n FROM $table WHERE n = 3", emptyList(), RowLimit.of(1)) { it.getValue<Long>("n") }.single()).isEqualTo(1L)
        }

        assertThat(sibling!!).failedThrowing<SqlAccessFailure.ConnectionHeldByTransaction>()
        assertThat(rowsOf(table)).containsExactly(2, 3)
    }

    @Test
    fun `calling through a held connection after its scope ended`() = test {

        val leaked = CompletableDeferred<suspend () -> Unit>()
        client.withConnection {
            val scope = kotlin.coroutines.coroutineContext
            leaked.complete { kotlinx.coroutines.withContext(scope.minusKey(kotlinx.coroutines.Job)) { client.update("SELECT 1") } }
        }

        val attempt = suspendCatchingFailures { leaked.await().invoke() }

        assertThat(attempt).failedThrowing<SqlAccessFailure.ConnectionScopeEnded>()
    }

    @Test
    fun `ending a stream after its first row, then writing and committing`() = test {

        val table = table()
        other.updateEach("INSERT INTO $table VALUES (:n)", (1..10).map { listOf("n" to it) })

        client.inTransaction {
            stream("SELECT n FROM $table ORDER BY n", emptyList()) { it.getValue<Int>("n") }.first()
            update("INSERT INTO $table VALUES (11)")
        }

        assertThat(rowsOf(table)).containsExactly(*(1..11).toList().toTypedArray())
    }

    @Test
    fun `writing in a transaction while collecting a stream from it`() = test {

        val table = table()
        val copies = table()
        other.updateEach("INSERT INTO $table VALUES (:n)", (1..5).map { listOf("n" to it) })

        client.inTransaction {
            stream("SELECT n FROM $table ORDER BY n", emptyList()) { it.getValue<Int>("n") }.collect { n -> update("INSERT INTO $copies VALUES (:n)", listOf("n" to n)) }
        }

        assertThat(rowsOf(copies)).containsExactly(1, 2, 3, 4, 5)
    }

    @Test
    fun `collecting a stream after its transaction ended`() = test {

        val stream = client.inTransaction { stream("SELECT 1 AS one", emptyList()) { it.getValue<Int>("one") } }

        val attempt = suspendCatchingFailures { stream.toList() }

        assertThat(attempt).failedThrowing<SqlAccessFailure.ConnectionScopeEnded>()
    }

    @AfterAll
    fun stop() {

        listOf(client, other, serializableByDefault, readOnlyByDefault).forEach(SqlClient::close)
        postgres.stop()
    }

    private suspend fun SqlTransaction.show(setting: String) = query("SHOW $setting", emptyList(), RowLimit.of(1)) { it.getValue<String>(setting) }.single()

    private suspend fun table(): String = "numbers_${names.incrementAndGet()}".also { other.update("CREATE TABLE $it (n INT PRIMARY KEY)") }

    private suspend fun rowsOf(table: String) = other.query("SELECT n FROM $table ORDER BY n", emptyList(), RowLimit.of(100)) { it.getValue<Int>("n") }.toList()

    // A role whose transactions are serializable unless they ask otherwise.
    private fun serializableRole() = postgres.createUser(Name("serializable_by_default"), Password("not-a-real-password")).also {
        postgres.newSqlClient(Name("sql-transaction-tests-setup")).use { setup -> kotlinx.coroutines.runBlocking { setup.update("ALTER ROLE serializable_by_default SET default_transaction_isolation = 'serializable'") } }
    }

    private fun readOnlyRole() = postgres.createUser(Name("read_only_by_default"), Password("not-a-real-password")).also {
        postgres.newSqlClient(Name("sql-transaction-tests-setup")).use { setup -> kotlinx.coroutines.runBlocking { setup.update("ALTER ROLE read_only_by_default SET default_transaction_read_only = on") } }
    }

    private inline fun <T> SqlClient.use(block: (SqlClient) -> T): T = try { block(this) } finally { close() }
}
