package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolInitialSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.SocketTimeout
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.TransactionIdleTimeout
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isSuccess
import assertk.assertions.prop
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.util.PSQLException
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlinx.coroutines.withTimeout
import sollecitom.libs.swissknife.test.utils.network.LoopbackRelay
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class SqlClientPoolTests : LifecycleManager by LifecycleManager.standard {

    private val postgres = newPostgresContainer().apply { start() }
    private val observer = postgres.newSqlClient(Name("sql-pool-tests-observer"))
    private val configuration = SqlAccessConfiguration(root = "postgres")
    private val names = AtomicInteger()

    @Test
    suspend fun `creating a client from an environment pointing at a running database`() {

        val readiness = configuration.newClient(environment(postgres.connectionOptions().schemeLessURI), clientName()).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    suspend fun `pairing a client with its readiness check`() {

        val client = configuration.newClient(environment(postgres.connectionOptions().schemeLessURI), clientName())

        val paired = client.withReadinessCheck()

        assertThat(paired.value).isSameInstanceAs(client)
        assertThat(paired.checkReadinessAndShutdown()).isEqualTo(ReadinessCheckResult.Passed)
    }

    @ParameterizedTest
    @ValueSource(strings = [MISSING_DATABASE_URL, UNREACHABLE_DATABASE_URL])
    suspend fun `a client of a database that doesn't exist or can't be reached isn't ready`(url: String) {

        val readiness = configuration.newClient(environment(URI(url.replace("{host}", postgres.host).replace("{port}", postgres.getMappedPort(5432).toString()))), clientName()).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @Test
    suspend fun `a closed client isn't ready`() {

        val client = configuration.newClient(environment(postgres.connectionOptions().schemeLessURI), clientName())
        stopAll { client.shutdown() }

        val readiness = client.withReadinessCheck().checkReadiness(timeout = READINESS_TIMEOUT)

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @Test
    suspend fun `checking the readiness of a client whose pool has no free connection`() {

        val client = postgres.newSqlClient(clientName(), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(0))).withReadinessCheck()
        holdingTheOnlyConnection(client.value) {
            val readiness = client.checkReadiness(timeout = READINESS_TIMEOUT)

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains(READINESS_TIMEOUT.toString())
        }
        stopAll { client.shutdown() }
    }

    @Test
    suspend fun `cancelling a readiness check`(): Unit = coroutineScope {

        val client = postgres.newSqlClient(clientName(), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(0)))
        holdingTheOnlyConnection(client) {
            var result: ReadinessCheckResult? = null
            val check = launch(start = CoroutineStart.UNDISPATCHED) { result = coroutineScope { PostgresReadinessCheck(client).readinessCheck(this) } }
            delay(100.milliseconds)
            check.cancelAndJoin()

            assertThat(check.isCancelled).isEqualTo(true)
            assertThat(result).isNull()
        }
        client.close()
    }

    // The configured timeout, never twice it, and under the pool's floor too; the failure names the pool's state.
    @ParameterizedTest
    @ValueSource(ints = [100, 500])
    suspend fun `waiting for a connection from a pool whose connections are all held`(acquireTimeoutMillis: Int) {

        val acquireTimeout = acquireTimeoutMillis.milliseconds
        val client = postgres.newSqlClient(clientName(), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(0), poolAcquireTimeout = acquireTimeout))
        holdingTheOnlyConnection(client) {
            val (attempt, waited) = measureTimedValue { suspendCatchingFailures { client.update("SELECT 1") } }

            val failure = assertThat(attempt).failedThrowing<SqlAccessFailure.ConnectionNotAcquired>()
            listOf("total=", "active=", "idle=", "waiting=").forEach { failure.prop(Throwable::message).transform { it.orEmpty() }.contains(it) }
            assertThat(waited).isBetween(acquireTimeout, acquireTimeout + 150.milliseconds)
        }
        client.close()
    }

    // A login slower than a caller's acquire timeout fails that caller, and carries on to serve the pool.
    @Test
    suspend fun `waiting for a first connection that opens slower than the acquire timeout`(): Unit = withTimeout(30.seconds) {

        postgres.relay().use { relay ->
            relay.answering = LoopbackRelay.Pace.FirstBytesAfter(1500.milliseconds)
            val name = clientName()
            val client = postgres.newSqlClient(name, options = postgres.optionsThrough(relay), settings = SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1), poolAcquireTimeout = 100.milliseconds))
            try {
                val (first, waited) = measureTimedValue { suspendCatchingFailures { client.update("SELECT 1") } }
                awaitUntil(within = 3.seconds) { observer.sessionsOf(name, states = setOf("idle")) >= 1L }
                val later = measureTimedValue { suspendCatchingFailures { client.update("SELECT 1") } }

                assertThat(first).failedThrowing<SqlAccessFailure.ConnectionNotAcquired>()
                assertThat(waited).isLessThan(400.milliseconds)
                assertThat(later.value).isSuccess()
                assertThat(later.duration).isLessThan(500.milliseconds)
            } finally {
                client.close()
            }
        }
    }

    // Today's rule: the first acquisition warms the pool to its initial size; once idle connections are evicted, the next one warms it again.
    @Test
    suspend fun `warming the pool at first use, and again after its idle connections are evicted`(): Unit = withTimeout(120.seconds) {

        val name = clientName()
        val client = postgres.newSqlClient(name, settings = SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(4), poolIdleTimeout = 10.seconds))
        try {
            val firstCall = measureTime { client.update("SELECT 1") }
            awaitUntil(within = 2.seconds) { observer.sessionsOf(name, states = setOf("idle", "active")) == 4L }
            awaitUntil(within = 60.seconds) { observer.sessionsOf(name, states = setOf("idle", "active")) == 0L }
            client.update("SELECT 1")
            awaitUntil(within = 2.seconds) { observer.sessionsOf(name, states = setOf("idle", "active")) == 4L }

            assertThat(firstCall).isLessThan(2.seconds)
        } finally {
            client.close()
        }
    }

    // The warm-up holds no connection, so callers share the connections a pool that can't grow already has.
    @Test
    suspend fun `warming a pool whose role may open only two connections`(): Unit = withTimeout(60.seconds) {

        val options = postgres.createUser(Name("two_connections_only"), Password("not-a-real-password"))
        observer.update("ALTER ROLE two_connections_only CONNECTION LIMIT 2")
        postgres.newSqlClient(clientName(), options = options, settings = SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(10), poolAcquireTimeout = 2.seconds)).use { client ->
            val calls = supervisorScope { (1..20).map { async { client.update("SELECT pg_sleep(0.05)") } }.also { it.joinAll() } }

            assertThat(calls.mapNotNull { it.getCompletionExceptionOrNull() }).isEmpty()
        }
    }

    // While the pool warms, the first caller takes the first connection it opens, not the last.
    @Test
    suspend fun `calling first while the pool warms through slow logins`(): Unit = withTimeout(30.seconds) {

        postgres.relay().use { relay ->
            relay.answering = LoopbackRelay.Pace.FirstBytesAfter(LOGIN)
            postgres.newSqlClient(clientName(), options = postgres.optionsThrough(relay), settings = SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(4))).use { client ->
                val took = measureTime { client.update("SELECT 1") }

                assertThat(took).isLessThan(LOGIN * 3 / 2)
            }
        }
    }

    // Left at the server's default, the client sends no SET for it, so the role's own setting holds; off sends 0.
    @Test
    suspend fun `leaving the transaction idle timeout to the server`() {

        val options = postgres.createUser(Name("idle_timeout_set_by_role"), Password("not-a-real-password"))
        observer.update("ALTER ROLE idle_timeout_set_by_role SET idle_in_transaction_session_timeout = '7s'")

        val byTheServer = postgres.newSqlClient(clientName(), options = options).use { it.transactionIdleTimeoutShown() }
        val off = postgres.newSqlClient(clientName(), options = options, settings = SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1), transactionIdleTimeout = TransactionIdleTimeout.Off)).use { it.transactionIdleTimeoutShown() }

        assertThat(byTheServer).isEqualTo("7s")
        assertThat(off).isEqualTo("0")
    }

    @Test
    suspend fun `running a statement that outlasts the statement timeout`() {

        postgres.newSqlClient(clientName(), settings = SqlClientSettings(statementTimeout = 1.seconds)).use { client ->
            val attempt = suspendCatchingFailures { client.update("SELECT pg_sleep(3)") }

            assertThat(attempt).failedThrowing<PSQLException>().prop(PSQLException::getSQLState).isEqualTo("57014")
        }
    }

    @Test
    suspend fun `stalling a stream beyond the transaction idle timeout`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        postgres.newSqlClient(name, settings = SqlClientSettings(transactionIdleTimeout = TransactionIdleTimeout.Limited(1.seconds), fetchSize = 2)).use { client ->
            val attempt = suspendCatchingFailures { client.inTransaction { stream("SELECT n FROM generate_series(1, 10) AS n", emptyList()) { }.collect { delay(2.seconds) } } }

            assertThat(attempt.isFailure).isEqualTo(true)
            awaitUntil { observer.sessionsOf(name) == 0L }
            client.holdEveryConnection(10)
        }
    }

    @Test
    suspend fun `reading from a server that stops answering mid-statement`(): Unit = withTimeout(30.seconds) {

        postgres.relay().use { relay ->
            postgres.newSqlClient(clientName(), options = postgres.optionsThrough(relay), settings = SqlClientSettings(statementTimeout = 1.seconds, socketTimeout = SocketTimeout.Configured(2.seconds))).use { client ->
                client.update("SELECT 1")
                relay.answering = LoopbackRelay.Pace.Silent

                val (attempt, took) = measureTimedValue { suspendCatchingFailures { client.update("SELECT 1") } }

                assertThat(attempt).failedThrowing<PSQLException>()
                assertThat(took).isBetween(2.seconds, 5.seconds)
            }
        }
    }

    // On a connection used under 0.5s earlier, so the pool doesn't check it first, a bounded read is one round trip.
    @Test
    suspend fun `reading boundedly through a slow network`(): Unit = withTimeout(30.seconds) {

        postgres.relay().use { relay ->
            postgres.newSqlClient(clientName(), options = postgres.optionsThrough(relay), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(1))).use { client ->
                client.update("SELECT 1")
                relay.answering = LoopbackRelay.Pace.EachChunkAfter(LATENCY)

                val took = measureTime { client.query("SELECT n FROM generate_series(1, 5) AS n", emptyList(), RowLimit.of(5)) { }.toList() }

                assertThat(took).isBetween(LATENCY, LATENCY * 2)
            }
        }
    }

    @AfterAll
    fun stop() {

        observer.close()
        postgres.stop()
    }

    private suspend fun SqlClient.transactionIdleTimeoutShown() = query("SHOW idle_in_transaction_session_timeout", emptyList(), RowLimit.of(1)) { it.getValue<String>("idle_in_transaction_session_timeout") }.single()

    private suspend fun holdingTheOnlyConnection(client: SqlClient, action: suspend () -> Unit) = coroutineScope {
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch { client.withConnection { held.complete(Unit); release.await() } }
        held.await()
        try {
            action()
        } finally {
            release.complete(Unit)
            holder.join()
        }
    }

    private fun clientName() = Name("sql-pool-tests-${names.incrementAndGet()}")

    private fun environment(url: URI) = Environment.from(configuration.connection.connection.url.name to url.toString(), configuration.connection.connection.username.name to postgres.username, configuration.connection.connection.password.name to postgres.password)

    private suspend fun ClientAndCheck<SqlClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness(timeout = LONG_ENOUGH) }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private suspend inline fun <T> SqlClient.use(block: (SqlClient) -> T): T = try { block(this) } finally { withContext(NonCancellable) { close() } }

    private companion object {
        // The container's server, asked for a database that doesn't exist.
        const val MISSING_DATABASE_URL = "postgresql://{host}:{port}/missing"
        // Nothing listens on port 1.
        const val UNREACHABLE_DATABASE_URL = "postgresql://localhost:1/database"
        val LONG_ENOUGH = 10.seconds
        val READINESS_TIMEOUT = 1.seconds
        val LATENCY = 300.milliseconds
        // How long the relay delays the server's first bytes on each connection, standing for a slow login.
        val LOGIN = 300.milliseconds
    }
}
