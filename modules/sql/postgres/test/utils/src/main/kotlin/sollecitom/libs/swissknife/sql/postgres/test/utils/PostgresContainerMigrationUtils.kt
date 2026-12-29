package sollecitom.libs.swissknife.sql.postgres.test.utils

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import sollecitom.libs.swissknife.sql.migrator.flyway.FlywayDatabase
import sollecitom.libs.swissknife.sql.migrator.flyway.applyFlywayMigrations
import sollecitom.libs.swissknife.sql.migrator.flyway.flywayDefaultLocations
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.migrator.flyway.postgres
import kotlinx.coroutines.runBlocking

/** Starts this container, then applies the migrations found at [locations], each in Flyway's form, such as `classpath:database/migrations`, through a connection named [applicationName] in the server's sessions. */
suspend fun PostgresDockerContainer.startAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations, applicationName: Name = MIGRATOR_NAME) {

    start()
    // The driver's own default TLS mode, which a migrator handing its URL to the driver had.
    SqlDatabaseMigrator.applyFlywayMigrations(database = FlywayDatabase.postgres(resolvedConnection(applicationName, defaultSslMode = PostgresSslMode.Prefer)), locations = locations)
}

/** Starts this container, then applies the migrations found at [locations], blocking the calling thread until they're applied. */
fun PostgresDockerContainer.startBlockingAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations, applicationName: Name = MIGRATOR_NAME) = runBlocking { startAndApplyMigrations(locations = locations, applicationName = applicationName) }

// What a test's migrations are called in the server's sessions unless the test names them.
private val MIGRATOR_NAME = Name("test-migrations")
