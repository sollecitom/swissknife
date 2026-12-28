package sollecitom.libs.swissknife.sql.postgres.test.utils

import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import sollecitom.libs.swissknife.sql.migrator.flyway.FlywayDatabase
import sollecitom.libs.swissknife.sql.migrator.flyway.applyFlywayMigrations
import sollecitom.libs.swissknife.sql.migrator.flyway.flywayDefaultLocations
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.migrator.flyway.postgres
import kotlinx.coroutines.runBlocking

/** Starts this container, then applies the migrations found at [locations], each in Flyway's form, such as `classpath:database/migrations`. */
suspend fun PostgresDockerContainer.startAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations) {

    start()
    SqlDatabaseMigrator.applyFlywayMigrations(connectionOptions = connectionOptions(), database = FlywayDatabase.postgres, locations = locations)
}

/** Starts this container, then applies the migrations found at [locations], blocking the calling thread until they're applied. */
fun PostgresDockerContainer.startBlockingAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations) = runBlocking { startAndApplyMigrations(locations = locations) }
