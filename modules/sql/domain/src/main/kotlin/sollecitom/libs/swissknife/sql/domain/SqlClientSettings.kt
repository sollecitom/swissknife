package sollecitom.libs.swissknife.sql.domain

import kotlin.time.Duration

/**
 * How a SQL database client connects and pools its connections: where and as whom it connects ([connectionOptions]), how long opening a connection may take, how many connections the pool opens at start and holds at most, how long a caller waits for a free one, and how long one may stay idle.
 * [SqlConnectionConfiguration.clientSettings] reads them from an environment.
 */
data class SqlClientSettings(val connectionOptions: SqlConnectionOptions, val connectionTimeout: Duration, val poolInitialSize: Int, val poolMaximumSize: Int, val poolAcquireTimeout: Duration, val poolMaximumIdleTime: Duration) {

    companion object
}
