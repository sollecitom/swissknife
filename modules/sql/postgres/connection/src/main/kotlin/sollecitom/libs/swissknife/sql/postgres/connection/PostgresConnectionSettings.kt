package sollecitom.libs.swissknife.sql.postgres.connection

import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import kotlin.time.Duration

/**
 * How long opening a connection to Postgres may take: the TCP connects of one attempt together, across every host ([connectionTimeout]); the silence each read may keep while a host's connection opens,
 * before the attempt moves to the next host ([responseTimeout]); and the whole opening of one connection, every host, TLS and authentication included ([loginTimeout]).
 * [PostgresConnectionConfiguration] reads them from an environment; [ResolvedPostgresConnection.of] checks them, each against the others.
 */
class PostgresConnectionSettings(
    val connectionTimeout: Duration = SqlConnectionConfiguration.defaultConnectionTimeout,
    val responseTimeout: Duration = PostgresConnectionConfiguration.defaultResponseTimeout,
    val loginTimeout: Duration = PostgresConnectionConfiguration.defaultLoginTimeout,
) {

    override fun toString() = "connection timeout $connectionTimeout, response timeout $responseTimeout, login timeout $loginTimeout"

    companion object
}
