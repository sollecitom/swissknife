package sollecitom.libs.swissknife.sql.postgres.migrator.flyway

import org.flywaydb.core.api.configuration.FluentConfiguration
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension
import sollecitom.libs.swissknife.sql.migrator.flyway.FlywayDatabase

/**
 * Postgres, with migrators taking turns through a session-level advisory lock.
 * Each migration and the history row recording it then commit in one transaction on one connection, so a migrator that dies can't leave a migration applied but unrecorded,
 * and a migration that can't run in a transaction, such as `CREATE INDEX CONCURRENTLY`, doesn't wait for ever on a transaction the migrator itself holds open.
 */
val FlywayDatabase.Companion.postgres: FlywayDatabase get() = PostgresFlywayDatabase

private object PostgresFlywayDatabase : FlywayDatabase {

    override fun configure(configuration: FluentConfiguration) {

        configuration.getConfigurationExtension(PostgreSQLConfigurationExtension::class.java).setTransactionalLock(false)
    }
}
