package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolInitialSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumSize
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEmpty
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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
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
    suspend fun `cancelling a bounded read while its parser holds the rows`() {

        val name = clientName()
        postgres.newSqlClient(name).use { client ->
            withTimeoutOrNull(200.milliseconds) { client.query("SELECT n FROM generate_series(1, 100) AS n", emptyList(), RowLimit.of(100)) { Thread.sleep(20) }.toList() }

            awaitUntil { observer.sessionsOf(name) == 0L }
            assertThat(client.query("SELECT 1 AS one", emptyList(), RowLimit.of(1)) { it.getValue<Int>("one") }.single()).isEqualTo(1)
            client.holdEveryConnection(CONTAINER_CLIENT_MAXIMUM)
        }
    }

    @Test
    suspend fun `cancelling a stream while its collector is slow`() {

        val name = clientName()
        postgres.newSqlClient(name, settings = SqlClientSettings(fetchSize = 10)).use { client ->
            withTimeoutOrNull(300.milliseconds) { client.inTransaction { stream("SELECT n FROM generate_series(1, 1000) AS n", emptyList()) { it.getValue<Int>("n") }.collect { delay(20) } } }

            awaitUntil { observer.sessionsOf(name) == 0L }
            client.holdEveryConnection(CONTAINER_CLIENT_MAXIMUM)
        }
    }

    @Test
    suspend fun `cancelling thousands of calls after random delays`(): Unit = withTimeout(120.seconds) {

        val name = clientName()
        val random = Random(42)
        postgres.newSqlClient(name, settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(8), poolInitialSize = PoolInitialSize.Configured(2), fetchSize = 5)).use { client ->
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
            assertThat(client.update("SELECT 1")).isEqualTo(1L)
            client.holdEveryConnection(8)
        }
    }

    @ParameterizedTest
    @EnumSource(Caller::class)
    suspend fun `cancelling callers waiting for a pool whose connections are all held`(caller: Caller): Unit = withTimeout(60.seconds) {

        postgres.newSqlClient(clientName(), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(2), poolInitialSize = PoolInitialSize.Configured(0))).use { client ->
            val releaseFirst = CompletableDeferred<Unit>()
            val releaseSecond = CompletableDeferred<Unit>()
            coroutineScope {
                val holders = listOf(releaseFirst, releaseSecond).map { release -> launch { client.withConnection { client.update("SELECT 1"); release.await() } } }
                delay(500.milliseconds)
                val waiters = (1..200).map { launch { caller.call(client) } }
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
            client.holdEveryConnection(2)
        }
    }

    // A one-hop call, a scope and a transaction each wait for a connection their own way.
    enum class Caller(val call: suspend (SqlClient) -> Unit) {
        OneHop({ client -> client.update("SELECT 1") }),
        Scope({ client -> client.withConnection { } }),
        Transaction({ client -> client.inTransaction { } }),
    }

    @Test
    suspend fun `cancelling one of two calls queued on the same transaction`(): Unit = coroutineScope {

        val name = clientName()
        postgres.newSqlClient(name).use { client ->
            client.inTransaction {
                val transaction = this
                val first = async { transaction.update("SELECT pg_sleep(2)") }
                delay(300.milliseconds)
                val second = launch { transaction.update("SELECT 1") }
                delay(100.milliseconds)
                second.cancelAndJoin()

                assertThat(first.await()).isEqualTo(1L)
            }
        }
    }

    @Test
    suspend fun `cancelling a call whose statement finished, inside a transaction, which then commits`() {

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
    suspend fun `cancelling a statement that the server aborts the transaction for`() {

        val table = table()
        postgres.newSqlClient(clientName()).use { client ->
            val attempt = suspendCatchingFailures {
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
    suspend fun `cancelling long statements in a bounded read, a stream, an update and a batch`(): Unit = withTimeout(60.seconds) {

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

                assertThat(took).isLessThan(CANCELLED_WELL_BEFORE_THE_STATEMENT)
                awaitUntil(within = CANCELLED_WELL_BEFORE_THE_STATEMENT) { observer.sessionsOf(name) == 0L }
            }
            client.holdEveryConnection(CONTAINER_CLIENT_MAXIMUM)
        }
    }

    // A fetch after the first runs without the driver marking its statement running, so the statement's own cancel would never reach it: it's cancelled through the session.
    @Test
    suspend fun `cancelling a stream while a later fetch waits on the server`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        postgres.newSqlClient(name, settings = SqlClientSettings(fetchSize = 2)).use { client ->
            val took = measureTime {
                withTimeoutOrNull(300.milliseconds) { client.inTransaction { stream("SELECT n, CASE WHEN n > 2 THEN pg_sleep(30) END FROM generate_series(1, 3) AS n", emptyList()) { }.collect { } } }
            }

            assertThat(took).isLessThan(CANCELLED_WELL_BEFORE_THE_STATEMENT)
            awaitUntil(within = CANCELLED_WELL_BEFORE_THE_STATEMENT) { observer.sessionsOf(name) == 0L }
            client.holdEveryConnection(CONTAINER_CLIENT_MAXIMUM)
        }
    }

    // A caller cancelled before its step's task starts runs nothing: its statement never reaches the server, and the transaction it was in commits.
    @Test
    suspend fun `cancelling a call in a transaction before its task starts`(): Unit = withTimeout(30.seconds) {

        val table = table()
        val tasks = HoldableExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1)), clientName(), tasks.asCoroutineDispatcher()).use { client ->
            client.inTransaction {
                val transaction = this
                coroutineScope {
                    tasks.hold()
                    val call = launch { transaction.update("INSERT INTO $table VALUES (1)") }
                    delay(100.milliseconds)
                    withTimeoutOrNull(1.seconds) { call.cancelAndJoin() }
                    tasks.release()
                    call.join()
                }
                update("INSERT INTO $table VALUES (2)")
            }
        }

        assertThat(rowsOf(table)).containsExactly(2)
    }

    // The cancel is a blocking call to the server, so it runs on the client's threads, never the caller's: the driver opens the cancel's socket on whichever thread cancels.
    @Test
    suspend fun `cancelling a call runs the cancel on the client's threads`(): Unit = withTimeout(30.seconds) {

        val clientThreads = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(CLIENT_THREAD, 0).factory())
        val options = postgres.connectionOptions().let { it.copy(schemeLessURI = URI("${it.schemeLessURI}?socketFactory=${RecordingSocketFactory::class.java.name}")) }
        SqlClient.of(options, SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1)), clientName(), clientThreads.asCoroutineDispatcher()).use { client ->
            client.update("SELECT 1")
            RecordingSocketFactory.openedBy.clear()

            withTimeoutOrNull(300.milliseconds) { client.update("SELECT pg_sleep(30)") }

            assertThat(RecordingSocketFactory.openedBy.toList()).isNotEmpty()
            assertThat(RecordingSocketFactory.openedBy.filterNot { it.startsWith(CLIENT_THREAD) }).isEmpty()
        }
    }

    // A caller cancelled just as its scope's connection is handed over takes it from the hand-over and returns it to the pool: its resumption waits on a held dispatcher while the task hands the connection over.
    @Test
    suspend fun `cancelling a caller just as its scope's connection is handed over`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        val clientTasks = HoldableExecutor()
        val callerTasks = HoldableExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(1)), name, clientTasks.asCoroutineDispatcher()).use { client ->
            clientTasks.hold()
            val caller = launch(callerTasks.asCoroutineDispatcher()) { client.withConnection { } }
            delay(200.milliseconds)
            callerTasks.hold()
            clientTasks.release()
            awaitUntil { observer.sessionsOf(name, states = setOf("idle")) == 1L }
            delay(200.milliseconds)
            caller.cancel()
            callerTasks.release()
            caller.join()

            assertThat(caller.isCancelled).isEqualTo(true)
            client.holdEveryConnection(1)
        }
    }

    // A call whose task the dispatcher refuses fails, saying so, rather than waiting for a task that never runs or looking like the caller's own cancellation: a one-hop call, a scope's acquisition, and a step on a held connection.
    @ParameterizedTest
    @EnumSource(RefusedTask::class)
    suspend fun `calling through a dispatcher that refuses the call's task`(refused: RefusedTask): Unit = withTimeout(30.seconds) {

        val tasks = RefusableExecutor()
        // A pool of one, so holding one connection afterwards shows the refused call kept none.
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(1)), clientName(), tasks.asCoroutineDispatcher()).use { client ->
            val call = supervisorScope { async { refused.call(client, tasks) }.also { withTimeout(5.seconds) { it.join() } } }
            tasks.refusing = false

            val failure = assertThat(call.getCompletionExceptionOrNull()).isNotNull()
            failure.isInstanceOf<IllegalStateException>()
            failure.transform { it.message.orEmpty() }.contains("dispatcher")
            failure.transform { generateSequence(it, Throwable::cause).any { cause -> cause is RejectedExecutionException } }.isEqualTo(true)
            client.holdEveryConnection(1)
        }
    }

    // A parser's own cancellation fails its call, saying it came from the call's code: the caller's coroutine would swallow a cancellation, and the dispatcher ran the call.
    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    suspend fun `reading with a parser that throws a cancellation`(insideATransaction: Boolean) {

        postgres.newSqlClient(clientName()).use { client ->
            val read: suspend SqlOperations.() -> List<Unit> = { query("SELECT 1", emptyList(), RowLimit.of(1)) { throw CancellationException(PARSERS_OWN) }.toList() }

            val attempt = suspendCatchingFailures { if (insideATransaction) client.inTransaction { read() } else client.read() }

            val failure = assertThat(attempt).failedThrowing<IllegalStateException>()
            failure.transform { it.message.orEmpty() }.doesNotContain("dispatcher")
            failure.transform { generateSequence(it, Throwable::cause).any { cause -> cause is CancellationException && cause.message == PARSERS_OWN } }.isEqualTo(true)
        }
    }

    // A call's last steps run to their end even once the client's executor has shut down, on kotlinx's fallback threads: a commit still commits.
    @Test
    suspend fun `committing after the client's executor shut down`(): Unit = withTimeout(30.seconds) {

        val table = table()
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1)), clientName(), executor.asCoroutineDispatcher()).use { client ->
            val attempt = suspendCatchingFailures {
                client.inTransaction {
                    update("INSERT INTO $table VALUES (1)")
                    executor.shutdown()
                }
            }

            assertThat(attempt).isSuccess()
        }
        assertThat(rowsOf(table)).containsExactly(1)
    }

    // A rollback still rolls back, so no session is left idle in its transaction, holding what it wrote.
    @Test
    suspend fun `rolling back after the client's executor shut down`(): Unit = withTimeout(30.seconds) {

        val table = table()
        val name = clientName()
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1)), name, executor.asCoroutineDispatcher()).use { client ->
            val attempt = suspendCatchingFailures {
                client.inTransaction {
                    update("INSERT INTO $table VALUES (1)")
                    executor.shutdown()
                    throw IllegalStateException("the action fails")
                }
            }

            assertThat(attempt).failedThrowing<IllegalStateException>()
            assertThat(observer.sessionsOf(name, states = setOf("idle in transaction", "idle in transaction (aborted)"))).isEqualTo(0L)
        }
        assertThat(rowsOf(table)).containsExactly()
    }

    // Releasing a scope's connection, and closing a stream's cursor, still happen, rather than failing as a cancellation.
    @Test
    suspend fun `ending a scope and a stream after the client's executor shut down`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1), fetchSize = 2), name, executor.asCoroutineDispatcher()).use { client ->
            val attempt = suspendCatchingFailures {
                client.withConnection {
                    client.inTransaction { stream("SELECT n FROM generate_series(1, 10) AS n", emptyList()) { it.getValue<Int>("n") }.first { executor.shutdown(); true } }
                }
            }

            assertThat(attempt).isSuccess()
            assertThat(observer.sessionsOf(name, states = setOf("idle in transaction", "idle in transaction (aborted)"))).isEqualTo(0L)
        }
    }

    // A caller cancelled once the executor has shut down still cancels its statement and waits for it, rather than leaving it running.
    @Test
    suspend fun `cancelling a statement after the client's executor shut down`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(1)), name, executor.asCoroutineDispatcher()).use { client ->
            val call = launch { client.update("SELECT pg_sleep(30)") }
            delay(300.milliseconds)
            executor.shutdown()

            val took = measureTime { call.cancelAndJoin() }

            assertThat(took).isLessThan(CANCELLED_WELL_BEFORE_THE_STATEMENT)
            awaitUntil(within = CANCELLED_WELL_BEFORE_THE_STATEMENT) { observer.sessionsOf(name) == 0L }
        }
    }

    // The warm-up starts atomically, so with the executor shut down it still puts the minimum idle back, and the pool doesn't go on opening connections for nobody.
    @Test
    suspend fun `warming the pool after the client's executor shut down`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        SqlClient.of(postgres.connectionOptions(), SqlClientSettings(poolInitialSize = PoolInitialSize.Configured(10)), name, executor.asCoroutineDispatcher()).use { client ->
            executor.shutdown()

            val attempt = suspendCatchingFailures { client.update("SELECT 1") }
            delay(2.seconds)

            assertThat(attempt).failedThrowing<IllegalStateException>()
            assertThat(observer.sessionsOf(name, states = setOf("idle", "active"))).isLessThan(3L)
        }
    }

    // Which task the dispatcher refuses: each call refuses from its first task on, except the step, which refuses only once its scope holds a connection.
    enum class RefusedTask(val call: suspend (SqlClient, RefusableExecutor) -> Unit) {
        OneHop({ client, tasks -> tasks.refusing = true; client.update("SELECT 1") }),
        Acquisition({ client, tasks -> tasks.refusing = true; client.withConnection { } }),
        Step({ client, tasks ->
            client.withConnection {
                tasks.refusing = true
                try {
                    client.update("SELECT 1")
                } finally {
                    tasks.refusing = false
                }
            }
        }),
    }

    // Runs its tasks on virtual threads, refusing every one while told to.
    class RefusableExecutor : Executor {

        @Volatile var refusing = false
        private val threads = Executors.newVirtualThreadPerTaskExecutor()

        override fun execute(task: Runnable) {
            if (refusing) throw RejectedExecutionException("this dispatcher runs nothing")
            threads.execute(task)
        }
    }

    // The commit is never cancelled midway, so a caller cancelled during it still commits.
    @Test
    suspend fun `cancelling a caller while its commit is slow`(): Unit = withTimeout(30.seconds) {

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
    suspend fun `cancelling a caller while the pool checks the idle connection it's about to lend`(): Unit = withTimeout(30.seconds) {

        val name = clientName()
        postgres.relay().use { relay ->
            postgres.newSqlClient(name, options = postgres.optionsThrough(relay), settings = SqlClientSettings(poolMaximumSize = PoolMaximumSize.Configured(1), poolInitialSize = PoolInitialSize.Configured(1))).use { client ->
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

    // Runs its tasks on virtual threads, except while held, when it queues them until released.
    private class HoldableExecutor : Executor {

        private val queued = ArrayDeque<Runnable>()
        private val threads = Executors.newVirtualThreadPerTaskExecutor()
        private var held = false

        @Synchronized fun hold() {
            held = true
        }

        @Synchronized fun release() {
            held = false
            while (queued.isNotEmpty()) threads.execute(queued.removeFirst())
        }

        @Synchronized override fun execute(task: Runnable) {
            if (held) queued.addLast(task) else threads.execute(task)
        }
    }

    private companion object {
        // The most connections a container's client holds: its initial size is 1, so its maximum is derived, 10.
        const val CONTAINER_CLIENT_MAXIMUM = 10

        // How soon a cancelled call returns, and its session ends, to show the cancel reached the server: far below the statements' 30-second sleep,
        // with room for a loaded machine, where the cancel's own connection to the server can take seconds.
        val CANCELLED_WELL_BEFORE_THE_STATEMENT = 10.seconds

        // What a parser's cancellation says, so a test finds it beneath the failure it becomes.
        const val PARSERS_OWN = "the parser's own cancellation"

        // What the client's own threads are named, in the test that checks where its cancel runs.
        const val CLIENT_THREAD = "sql-client-thread-"
    }

    private suspend fun table(): String = "numbers_${names.incrementAndGet()}".also { observer.update("CREATE TABLE $it (n INT)") }

    private suspend fun rowsOf(table: String) = observer.query("SELECT n FROM $table ORDER BY n", emptyList(), RowLimit.of(100)) { it.getValue<Int>("n") }.toList()

    private suspend inline fun <T> SqlClient.use(block: (SqlClient) -> T): T = try { block(this) } finally { withContext(NonCancellable) { close() } }
}
