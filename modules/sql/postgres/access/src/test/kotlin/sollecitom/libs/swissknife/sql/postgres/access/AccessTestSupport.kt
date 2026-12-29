package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withTimeout
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.test.utils.network.LoopbackRelay
import java.net.InetSocketAddress
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** How many sessions named [applicationName] the server holds in [states], as `pg_stat_activity` shows them; never counts the asking session. */
internal suspend fun SqlClient.sessionsOf(applicationName: Name, states: Set<String> = BUSY): Long =
    query("SELECT count(*) AS n FROM pg_stat_activity WHERE application_name = :name AND state = ANY(:states) AND pid <> pg_backend_pid()", listOf("name" to applicationName.value, "states" to states.toTypedArray()), RowLimit.of(1)) { it.getValue<Long>("n") }.single()

/** The states of a session that holds a statement or a transaction open. */
internal val BUSY = setOf("active", "idle in transaction", "idle in transaction (aborted)")

/** Waits until [condition] holds, checking every few milliseconds, failing after [within]. */
internal suspend fun awaitUntil(within: Duration = 5.seconds, condition: suspend () -> Boolean) = withTimeout(within) {
    while (!condition()) delay(20.milliseconds)
}

/** A relay in front of this container's database, through which a test can slow, silence or cut the client's connections. */
internal fun PostgresDockerContainer.relay() = LoopbackRelay(InetSocketAddress(host, getMappedPort(PostgresDockerContainer.PORT)))

/** This container's connection options, through [relay]. */
internal fun PostgresDockerContainer.optionsThrough(relay: LoopbackRelay): SqlConnectionOptions = connectionOptions().let { it.copy(schemeLessURI = URI("postgresql://${relay.address}/$databaseName")) }
