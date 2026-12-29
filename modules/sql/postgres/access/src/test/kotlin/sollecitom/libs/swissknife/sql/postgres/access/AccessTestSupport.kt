package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withTimeout
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.test.utils.network.LoopbackRelay
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.SocketFactory
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.ContinuationInterceptor
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** How many sessions named [applicationName] the server holds in [states], as `pg_stat_activity` shows them; never counts the asking session. */
internal suspend fun SqlClient.sessionsOf(applicationName: Name, states: Set<String> = BUSY): Long =
    query("SELECT count(*) AS n FROM pg_stat_activity WHERE application_name = :name AND state = ANY(:states) AND pid <> pg_backend_pid()", listOf("name" to applicationName.value, "states" to states.toTypedArray()), RowLimit.of(1)) { it.getValue<Long>("n") }.single()

/** The states of a session that holds a statement or a transaction open. */
internal val BUSY = setOf("active", "idle in transaction", "idle in transaction (aborted)")

/**
 * Holds [count] of this client's connections at once, each through its own `withConnection`, failing after [within] if the pool can't lend them all.
 * Run with [count] at the pool's maximum, it shows a connection leaked by an earlier call, whether it's busy on the server or idle, which counting sessions can't.
 */
internal suspend fun SqlClient.holdEveryConnection(count: Int, within: Duration = 5.seconds) = withTimeout(within) {
    val arrived = AtomicInteger()
    val everyoneHolds = CompletableDeferred<Unit>()
    coroutineScope {
        repeat(count) {
            launch {
                withConnection {
                    if (arrived.incrementAndGet() == count) everyoneHolds.complete(Unit)
                    everyoneHolds.await()
                }
            }
        }
    }
}

/**
 * Runs [block] and returns what it returned, or the failure it threw, as the failure policy's `catchingFailures` does, keeping this coroutine's context but its job and dispatcher, so a client's calls inside still find their scope.
 * It blocks, as the policy has no suspending form yet; once it has, this goes, and its callers use the policy's own `suspendCatchingFailures`.
 */
internal suspend fun <RESULT> suspendCatchingFailures(block: suspend () -> RESULT): Result<RESULT> {
    val context = currentCoroutineContext().minusKey(Job).minusKey(ContinuationInterceptor)
    return catchingFailures { runBlocking(context) { block() } }
}

/** A socket factory the driver loads by name (`socketFactory=…`), recording the thread that opens each socket, so a test sees where a blocking call to the server ran. */
class RecordingSocketFactory : SocketFactory() {

    private val sockets = SocketFactory.getDefault()

    override fun createSocket(): Socket = recorded { sockets.createSocket() }

    override fun createSocket(host: String, port: Int): Socket = recorded { sockets.createSocket(host, port) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = recorded { sockets.createSocket(host, port, localHost, localPort) }

    override fun createSocket(host: InetAddress, port: Int): Socket = recorded { sockets.createSocket(host, port) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = recorded { sockets.createSocket(address, port, localAddress, localPort) }

    private fun recorded(open: () -> Socket): Socket = open().also { openedBy += Thread.currentThread().name }

    companion object {

        /** The name of the thread that opened each socket, in order. */
        val openedBy: MutableList<String> = CopyOnWriteArrayList()
    }
}

/** Waits until [condition] holds, checking every few milliseconds, failing after [within]. */
internal suspend fun awaitUntil(within: Duration = 5.seconds, condition: suspend () -> Boolean) = withTimeout(within) {
    while (!condition()) delay(20.milliseconds)
}

/** A relay in front of this container's database, through which a test can slow, silence or cut the client's connections. */
internal fun PostgresDockerContainer.relay() = LoopbackRelay(InetSocketAddress(host, getMappedPort(PostgresDockerContainer.PORT)))

/** This container's connection options, through [relay]. */
internal fun PostgresDockerContainer.optionsThrough(relay: LoopbackRelay): SqlConnectionOptions = connectionOptions().let { it.copy(schemeLessURI = URI("postgresql://${relay.address}/$databaseName")) }
