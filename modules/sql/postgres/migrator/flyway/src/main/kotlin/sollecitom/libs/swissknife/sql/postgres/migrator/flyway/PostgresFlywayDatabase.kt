package sollecitom.libs.swissknife.sql.postgres.migrator.flyway

import org.flywaydb.core.api.configuration.FluentConfiguration
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension
import sollecitom.libs.swissknife.sql.migrator.flyway.FlywayDatabase
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection.NetworkTimeoutOnceOpen

/**
 * The Postgres database at [connection], with migrators taking turns through a session-level advisory lock.
 * Each migration and the history row recording it then commit in one transaction on one connection, so a migrator that dies can't leave a migration applied but unrecorded,
 * and a migration that can't run in a transaction, such as `CREATE INDEX CONCURRENTLY`, doesn't wait for ever on a transaction the migrator itself holds open.
 * Opening the connection is bounded as [connection] resolved it; once it's open, each statement waits for the server as long as a migration takes.
 */
fun FlywayDatabase.Companion.postgres(connection: ResolvedPostgresConnection): FlywayDatabase = PostgresFlywayDatabase(connection)

private class PostgresFlywayDatabase(private val connection: ResolvedPostgresConnection) : FlywayDatabase {

    override fun dataSource() = connection.dataSource(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.None)

    override fun configure(configuration: FluentConfiguration) {

        configuration.getConfigurationExtension(PostgreSQLConfigurationExtension::class.java).setTransactionalLock(false)
    }

    override fun toString() = connection.toString()
}
