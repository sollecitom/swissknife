package sollecitom.libs.swissknife.sql.domain

import kotlin.time.Duration

/**
 * What a SQL database client is created from: where and as whom it connects ([connectionOptions]), how long opening the TCP connection may take, the most connections its pool holds, and how long a caller waits for one.
 * [SqlConnectionConfiguration.clientSettings] reads them from an environment. It prints its settings but never the connection options, whose URL may carry credentials.
 */
class SqlClientSettings internal constructor(val connectionOptions: SqlConnectionOptions, val connectionTimeout: Duration, val poolMaximumSize: Int, val poolAcquireTimeout: Duration) {

    override fun toString() = "SQL client settings: connection timeout $connectionTimeout, pool maximum size $poolMaximumSize, pool acquire timeout $poolAcquireTimeout"

    companion object
}
