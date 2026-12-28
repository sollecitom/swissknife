package sollecitom.libs.swissknife.sql.migrator.flyway

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator

/**
 * A migrator applying the versioned SQL migrations found at [locations] to the [database] at [connectionOptions].
 * Each location is in Flyway's form, such as `classpath:database/migrations`, and the migrations from every location run together, in the order of their versions.
 */
fun SqlDatabaseMigrator.Companion.flyway(connectionOptions: SqlConnectionOptions, database: FlywayDatabase, locations: Set<String> = flywayDefaultLocations): SqlDatabaseMigrator = FlywayDatabaseMigrator(connectionOptions, database, locations)

/** Applies the migrations found at [locations] to the [database] at [connectionOptions], as [flyway] describes. */
suspend fun SqlDatabaseMigrator.Companion.applyFlywayMigrations(connectionOptions: SqlConnectionOptions, database: FlywayDatabase, locations: Set<String> = flywayDefaultLocations) {

    SqlDatabaseMigrator.flyway(connectionOptions, database, locations).use { it.applyMigrations() }
}

/** Where migrations are found unless told otherwise: the `database/migrations` folder on the classpath. */
val SqlDatabaseMigrator.Companion.flywayDefaultLocations: Set<String> get() = FlywayDatabaseMigrator.defaultLocations

internal class FlywayDatabaseMigrator(private val connectionOptions: SqlConnectionOptions, private val database: FlywayDatabase, private val locations: Set<String>) : SqlDatabaseMigrator {

    override suspend fun applyMigrations() {

        logger.info { "Started running migrations from $locations against ${connectionOptions.jdbcURI}" }
        val applied = withContext(Dispatchers.IO) { flyway().migrate().migrationsExecuted }
        logger.info { "Finished running migrations from $locations against ${connectionOptions.jdbcURI}: $applied applied" }
    }

    override suspend fun stop() {}

    private fun flyway(): Flyway {

        val configuration = Flyway.configure().apply {
            dataSource(connectionOptions.jdbcURI.toString(), connectionOptions.user.value, connectionOptions.password.value)
            locations(*this@FlywayDatabaseMigrator.locations.toTypedArray())
            // Flyway would otherwise skip a misnamed file or a missing location with a warning, and the run would succeed with the schema behind.
            validateMigrationNaming(true)
            failOnMissingLocations(true)
        }
        database.configure(configuration)
        return configuration.load()
    }

    companion object : Loggable() {

        internal val defaultLocations = setOf("classpath:database/migrations")
    }
}
