package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionSettings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * How a [SqlClient] behaves, beside where it connects: how its connections open ([connection]), its pool, and the bounds on each statement, idle transaction and read.
 * [SqlAccessConfiguration] reads them from an environment; both it and `PostgresDockerContainer.newSqlClient` check them, each against the others, refusing every problem at once.
 */
data class SqlClientSettings(
    val connection: PostgresConnectionSettings = PostgresConnectionSettings(),
    /** The most connections the pool holds; nothing derives it: `max(10, poolInitialSize)`. */
    val poolMaximumSize: Int? = null,
    /** How many connections the pool opens at first use, and again whenever it finds none idle and fewer than this many open. */
    val poolInitialSize: Int = 10,
    /** How many idle connections the pool keeps open however long they idle. */
    val poolMinimumIdle: Int = 0,
    /** How long a call waits for a connection from the pool. */
    val poolAcquireTimeout: Duration = 10.seconds,
    /** How long a connection beyond [poolMinimumIdle] may idle before it's closed, at least 10s. */
    val poolIdleTimeout: Duration = 30.minutes,
    /** How long a connection may live, at least 30s, or [Duration.INFINITE] for no limit. */
    val poolMaximumLifetime: Duration = Duration.INFINITE,
    /** How long the server lets each statement run. */
    val statementTimeout: Duration = 30.seconds,
    /** How long the server lets a transaction idle between statements, or [Duration.INFINITE] for no limit. */
    val transactionIdleTimeout: Duration = Duration.INFINITE,
    /** How long each read on an open connection waits, above [statementTimeout]; nothing derives it: [statementTimeout] plus 10s. */
    val socketTimeout: Duration? = null,
    /** How many rows each fetch of a stream reads. */
    val fetchSize: Int = 1000,
) {

    /** The most connections the pool holds, as given or derived. */
    val effectivePoolMaximumSize: Int get() = poolMaximumSize ?: maxOf(DERIVED_MINIMUM_POOL_SIZE, poolInitialSize)

    /** How long each read on an open connection waits, as given or derived. */
    val effectiveSocketTimeout: Duration get() = socketTimeout ?: (statementTimeout + SOCKET_TIMEOUT_MARGIN)

    override fun toString() = "$connection, pool of at most $effectivePoolMaximumSize (initially $poolInitialSize, at least $poolMinimumIdle idle), acquire timeout $poolAcquireTimeout, idle timeout $poolIdleTimeout, " +
        "maximum lifetime ${poolMaximumLifetime.orUnlimited()}, statement timeout $statementTimeout, transaction idle timeout ${transactionIdleTimeout.orUnlimited()}, socket timeout $effectiveSocketTimeout, fetch size $fetchSize"

    private fun Duration.orUnlimited() = if (isInfinite()) "unlimited" else toString()

    companion object {
        internal const val DERIVED_MINIMUM_POOL_SIZE = 10
        internal val SOCKET_TIMEOUT_MARGIN = 10.seconds
    }
}
