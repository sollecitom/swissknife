package sollecitom.libs.swissknife.sql.postgres.access

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import sollecitom.libs.swissknife.test.utils.network.LoopbackRelay
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

// Sessions are counted on the server, by each client's own application name, so nothing here reaches into the client.
@TestInstance(PER_CLASS)
class SqlCancellationTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val observer = postgres.newSqlClient(Name("sql-cancellation-tests-observer"))
    private val names = AtomicInteger()

    @Test
    fun `cancelling a bounded read while its parser holds the rows`() = test {

        val name = clientName()
        postgres.newSqlClient(name).use { client ->
            withTimeoutOrNull(200.milliseconds) { client.query("SELECT n FROM generate_series(1, 100) AS n", emptyList(), RowLimit.of(100)) { Thread.sleep(20) }.toList() }

            awaitUntil { observer.sessionsOf(name) == 0L }
            assertThat(client.query("SELECT 1 AS one", emptyList(), RowLimit.of(1)) { it.getValue<Int>("one") }.single()).isEqualTo(1)
        }
    }

    @Test
    fun `cancelling a stream while its collector is slow`() = test {

        val name = clientName()
        postgres.newSqlClient(name, settings = SqlClientSettings(fetchSize = 10)).use { client ->
            withTimeoutOrNull(300.milliseconds) { client.inTransaction { stream("SELECT n FROM generate_series(1, 1000) AS n", emptyList()) { it.getValue<Int>("n") }.collect { delay(20) } } }

            awaitUntil { observer.sessionsOf(name) == 0L }
        }
    }

    @Test
    fun `cancelling thousands of calls after random delays`() = test(timeout = 120.seconds) {

        val name = clientName()
        val random = Random(42)
        postgres.newSqlClient(name, settings = SqlClientSettings(poolMaximumSize = 8, poolInitialSize = 2, fetchSize = 5)).use { client ->
            coroutineScope {
                repeat(2000) { index ->
                    val call = launch {
                        when (index % 4) {
                            0 -> client.query("SELECT pg_sleep(0.01), n FROM generate_series(1, 20) AS n", emptyList(), RowLimit.of(20)) { }.toList()
                            1 -> client.update("SELECT pg_sleep(0.02)")
                            2 -> client.inTransaction { stream("SELECT n FROM generate_series(1, 50) AS n", emptyList()) { }.collect { delay(1) } }
                            else -> client.withConnection { client.update("SELECT pg_sleep(0.01)"); client.inTransaction { update("SELECT pg_sleep(0.01)") } }
                        }
                    }
                    launch {
                        delay(random.nextLong(0, 40).milliseconds)
                        call.cancel()
                    }
                }
            }

            awaitUntil(within = 10.seconds) { observer.sessionsOf(name) == 0L }
            assertThat(client.query("SELECT 1 AS n", emptyList(), RowLimit.of(1)) { it.getValue<Int>("n") }.toList()).containsExactly(1)
        }
    }

    @Test
    fun `cancelling callers waiting for a pool whose connections are all held`() = test(timeout = 60.seconds) {

        postgres.newSqlClient(clientName(), settings = SqlClientSettings(poolMaximumSize = 2, poolInitialSize = 0)).use { client ->
            val releaseFirst = CompletableDeferred<Unit>()
            val releaseSecond = CompletableDeferred<Unit>()
            coroutineScope {
                val holders = listOf(releaseFirst, releaseSecond).map { release -> launch { client.withConnection { client.update("SELECT 1"); release.await() } } }
                delay(500.milliseconds)
                val waiters = (1..200).map { launch { client.update("SELECT 1") } }
                delay(200.milliseconds)
                waiters.forEach { it.cancelAndJoin() }

                val live = async { client.update("SELECT 1") }
                delay(100.milliseconds)
                val tookAfterRelease = measureTime {
                    releaseFirst.complete(Unit)
                    live.await()
                }
                releaseSecond.complete(Unit)
                holders.forEach { it.join() }

                assertThat(tookAfterRelease).isLessThan(500.milliseconds)
            }
        }
    }

    @Test
    fun `cancelling one of two calls queued on the same transaction`() = test {

        val name = clientName()
        postgres.newSqlClient(name).use { client ->
            client.inTransaction {
                val transaction = this
                val first = async { transaction.update("SELECT pg_sleep(2)") }
                delay(300.milliseconds)
                val second = launch { transaction.update("SELECT 1") }
                delay(100.milliseconds)
                second.cancelAndJoin()

                assertThat(runCatching { first.await() }).isSuccess()
            }
        }
    }

    @Test
    fun `cancelling a call whose statement finished, inside a transaction, which then commits`() = test {

        val table = table()
        postgres.newSqlClient(clientName()).use { client ->
            client.inTransaction {
                withTimeoutOrNull(100.milliseconds) { query("SELECT n FROM generate_series(1, 10) AS n", emptyList(), RowLimit.of(10)) { Thread.sleep(50) }.toList() }
                update("INSERT INTO $table VALUES (1)")
            }
        }

        assertThat(rowsOf(table)).containsExactly(1)
    }

    @Test
    fun `cancelling a statement that the server aborts the transaction for`() = test {

        val table = table()
        postgres.newSqlClient(clientName()).use { client ->
            val attempt = runCatching {
                client.inTransaction {
                    update("INSERT INTO $table VALUES (1)")
                    withTimeoutOrNull(300.milliseconds) { update("SELECT pg_sleep(30)") }
                    update("INSERT INTO $table VALUES (2)")
                }
            }

            assertThat(attempt).failedThrowing<SqlAccessFailure.StatementCancelled>()
        }
        assertThat(rowsOf(table)).containsExactly()
    }

    @Test
    fun `cancelling long statements in a bounded read, a stream, an update and a batch`() = test(timeout = 60.seconds) {

        val name = clientName()
        postgres.newSqlClient(name).use { client ->
            val calls: List<suspend () -> Unit> = listOf(
                { client.query("SELECT pg_sleep(30)", emptyList(), RowLimit.of(1)) { }.toList() },
                { client.inTransaction { stream("SELECT pg_sleep(30)", emptyList()) { }.toList() } },
                { client.update("SELECT pg_sleep(30)") },
                { client.updateEach("INSERT INTO ${table()} SELECT 1 FROM pg_sleep(:seconds)", listOf(listOf("seconds" to 30.0))) },
            )
            calls.forEach { call ->
                val took = measureTime { withTimeoutOrNull(300.milliseconds) { call() } }

                assertThat(took).isLessThan(2.seconds)
                awaitUntil(within = 2.seconds) { observer.sessionsOf(name) == 0L }
            }
        }
    }

    // The commit is never cancelled midway, so a caller cancelled during it still commits.
    @Test
    fun `cancelling a caller while its commit is slow`() = test(timeout = 30.seconds) {

        val table = table()
        val name = clientName()
        postgres.relay().use { relay ->
            postgres.newSqlClient(name, options = postgres.optionsThrough(relay)).use { client ->
                val committing = launch {
                    client.inTransaction {
                        update("INSERT INTO $table VALUES (1)")
                        relay.sending = LoopbackRelay.Pace.EachChunkAfter(1.seconds)
                    }
                }
                delay(300.milliseconds)
                committing.cancelAndJoin()
                relay.sending = LoopbackRelay.Pace.AtOnce

                awaitUntil { observer.sessionsOf(name) == 0L }
            }
        }
        assertThat(rowsOf(table)).containsExactly(1)
    }

    // Interrupting a pool's check of an idle connection closes a healthy socket; the client never interrupts it, so the connection stays open.
    @Test
    fun `cancelling a caller while the pool checks the idle connection it's about to lend`() = test(timeout = 30.seconds) {

        val name = clientName()
        postgres.relay().use { relay ->
            postgres.newSqlClient(name, options = postgres.optionsThrough(relay), settings = SqlClientSettings(poolMaximumSize = 1, poolInitialSize = 1)).use { client ->
                client.update("SELECT 1")
                delay(700.milliseconds)
                relay.sending = LoopbackRelay.Pace.EachChunkAfter(500.milliseconds)
                val caller = launch { client.update("SELECT 1") }
                delay(200.milliseconds)
                caller.cancelAndJoin()
                relay.sending = LoopbackRelay.Pace.AtOnce
                delay(1.seconds)

                assertThat(observer.sessionsOf(name, states = setOf("idle", "active"))).isEqualTo(1L)
                assertThat(relay.openConnections).isEqualTo(1)
            }
        }
    }

    @AfterAll
    fun stop() {

        observer.close()
        postgres.stop()
    }

    private fun clientName() = Name("sql-cancellation-tests-${names.incrementAndGet()}")

    private suspend fun table(): String = "numbers_${names.incrementAndGet()}".also { observer.update("CREATE TABLE $it (n INT)") }

    private suspend fun rowsOf(table: String) = observer.query("SELECT n FROM $table ORDER BY n", emptyList(), RowLimit.of(100)) { it.getValue<Int>("n") }.toList()

    private suspend inline fun <T> SqlClient.use(block: (SqlClient) -> T): T = try { block(this) } finally { withContext(NonCancellable) { close() } }
}
