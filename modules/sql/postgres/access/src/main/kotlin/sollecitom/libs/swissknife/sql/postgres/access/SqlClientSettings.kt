package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionSettings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * How a [SqlClient] behaves, beside where it connects: how its connections open ([connection]), its pool, and the bounds on each statement, idle transaction and read.
 * [SqlAccessConfiguration] reads them from an environment; both it and [SqlClient.Companion.of] check them, each against the others, refusing every problem at once.
 */
data class SqlClientSettings(
    val connection: PostgresConnectionSettings = PostgresConnectionSettings(),
    /** The most connections the pool holds. */
    val poolMaximumSize: PoolMaximumSize = PoolMaximumSize.Derived,
    /** How many connections the pool opens at first use, and again whenever it finds none idle and fewer than this many open. */
    val poolInitialSize: PoolInitialSize = PoolInitialSize.Derived,
    /** How many idle connections the pool keeps open however long they idle. */
    val poolMinimumIdle: Int = 0,
    /** How long a call waits for a connection from the pool. */
    val poolAcquireTimeout: Duration = 10.seconds,
    /** How long a connection beyond [poolMinimumIdle] may idle before it's closed, at least 10s. */
    val poolIdleTimeout: Duration = 30.minutes,
    /** How long a connection may live. */
    val poolMaximumLifetime: PoolMaximumLifetime = PoolMaximumLifetime.Unlimited,
    /** How long the server lets each statement run. */
    val statementTimeout: Duration = 30.seconds,
    /** How long the server lets a transaction idle between statements. */
    val transactionIdleTimeout: TransactionIdleTimeout = TransactionIdleTimeout.ServerDefault,
    /** How long each read on an open connection waits; it must outlast [statementTimeout]. */
    val socketTimeout: SocketTimeout = SocketTimeout.Derived,
    /** How many rows each fetch of a stream reads. */
    val fetchSize: Int = 1000,
) {

    /** The most connections the pool holds, as configured or derived. */
    val effectivePoolMaximumSize: Int get() = when (poolMaximumSize) {
        is PoolMaximumSize.Configured -> poolMaximumSize.size
        PoolMaximumSize.Derived -> maxOf(DEFAULT_POOL_SIZE, (poolInitialSize as? PoolInitialSize.Configured)?.size ?: DEFAULT_POOL_SIZE)
    }

    /** How many connections the pool opens at first use, as configured or derived. */
    val effectivePoolInitialSize: Int get() = when (poolInitialSize) {
        is PoolInitialSize.Configured -> poolInitialSize.size
        PoolInitialSize.Derived -> minOf(DEFAULT_POOL_SIZE, effectivePoolMaximumSize)
    }

    /** How long each read on an open connection waits, as configured or derived. */
    val effectiveSocketTimeout: Duration get() = when (socketTimeout) {
        is SocketTimeout.Configured -> socketTimeout.duration
        SocketTimeout.Derived -> statementTimeout + SOCKET_TIMEOUT_MARGIN
    }

    override fun toString() = "$connection, pool of at most $effectivePoolMaximumSize (initially $effectivePoolInitialSize, at least $poolMinimumIdle idle), acquire timeout $poolAcquireTimeout, idle timeout $poolIdleTimeout, " +
        "maximum lifetime $poolMaximumLifetime, statement timeout $statementTimeout, transaction idle timeout $transactionIdleTimeout, socket timeout $effectiveSocketTimeout, fetch size $fetchSize"

    /** The most connections the pool holds: configured, or derived as r2dbc-pool did, 10, or the initial size if that's larger. */
    sealed interface PoolMaximumSize {

        data object Derived : PoolMaximumSize {
            override fun toString() = "derived"
        }

        data class Configured(val size: Int) : PoolMaximumSize {
            override fun toString() = "$size"
        }
    }

    /** How many connections the pool opens at first use: configured, or derived as r2dbc-pool did, 10, or the maximum size if that's smaller. */
    sealed interface PoolInitialSize {

        data object Derived : PoolInitialSize {
            override fun toString() = "derived"
        }

        data class Configured(val size: Int) : PoolInitialSize {
            override fun toString() = "$size"
        }
    }

    /** How long a connection may live: unlimited, or at least 30s. */
    sealed interface PoolMaximumLifetime {

        data object Unlimited : PoolMaximumLifetime {
            override fun toString() = "unlimited"
        }

        data class Limited(val duration: Duration) : PoolMaximumLifetime {
            override fun toString() = "$duration"
        }
    }

    /** How long the server lets a transaction idle between statements: the server's own setting, which the client leaves alone; off, whatever the server sets; or a duration. */
    sealed interface TransactionIdleTimeout {

        data object ServerDefault : TransactionIdleTimeout {
            override fun toString() = "the server's default"
        }

        data object Off : TransactionIdleTimeout {
            override fun toString() = "off"
        }

        data class Limited(val duration: Duration) : TransactionIdleTimeout {
            override fun toString() = "$duration"
        }
    }

    /** How long each read on an open connection waits: configured, or derived as the statement timeout plus 10s. */
    sealed interface SocketTimeout {

        data object Derived : SocketTimeout {
            override fun toString() = "derived"
        }

        data class Configured(val duration: Duration) : SocketTimeout {
            override fun toString() = "$duration"
        }
    }

    companion object {
        internal const val DEFAULT_POOL_SIZE = 10
        internal val SOCKET_TIMEOUT_MARGIN = 10.seconds
    }
}
