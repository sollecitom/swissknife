package sollecitom.libs.swissknife.sql.postgres.test.utils

import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import sollecitom.libs.swissknife.sql.migrator.flyway.applyFlywayMigrations
import sollecitom.libs.swissknife.sql.migrator.flyway.flywayDefaultLocations
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import kotlinx.coroutines.runBlocking

suspend fun PostgresDockerContainer.startAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations) {

    start()
    SqlDatabaseMigrator.applyFlywayMigrations(connectionOptions = connectionOptions(), locations = locations)
}

fun PostgresDockerContainer.startBlockingAndApplyMigrations(locations: Set<String> = SqlDatabaseMigrator.flywayDefaultLocations) = runBlocking { startAndApplyMigrations(locations = locations) }
