package sollecitom.libs.swissknife.sql.domain

import kotlin.time.Duration

/**
 * How a SQL database client connects and pools its connections: how long opening a connection may take, how many connections the pool opens at start and holds at most, and how long one may stay idle.
 * [SqlConnectionConfiguration.clientSettings] reads them from an environment.
 */
data class SqlClientSettings(val connectionTimeout: Duration, val poolInitialSize: Int, val poolMaximumSize: Int, val poolMaximumIdleTime: Duration) {

    companion object
}
