package sollecitom.libs.swissknife.sql.domain

import kotlin.time.Duration

/**
 * What a SQL database client is created from: where and as whom it connects ([connectionOptions]), how long opening the TCP connection may take, the most connections its pool holds, and how long a caller waits for one.
 * [SqlConnectionConfiguration.clientSettings] reads them from an environment. It prints its settings but never the connection options, whose URL may carry credentials.
 */
class SqlClientSettings internal constructor(val connectionOptions: SqlConnectionOptions, val connectionTimeout: Duration, val poolMaximumSize: PoolMaximumSize, val poolAcquireTimeout: Duration) {

    override fun toString() = "SQL client settings: connection timeout $connectionTimeout, pool maximum size $poolMaximumSize, pool acquire timeout $poolAcquireTimeout"

    /** The most connections the pool holds at once: one configured, or one the pool derives. */
    sealed interface PoolMaximumSize {

        /** Left to the pool, which takes 10, or the initial size if that's larger. */
        data object DerivedByThePool : PoolMaximumSize {
            override fun toString() = "derived by the pool"
        }

        /** Set by the environment or the connection URL. */
        data class Configured(val size: Int) : PoolMaximumSize {
            override fun toString() = "$size"
        }
    }

    companion object
}
