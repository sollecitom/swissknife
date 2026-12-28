package sollecitom.libs.swissknife.sql.migrator.flyway

import org.flywaydb.core.api.configuration.FluentConfiguration

/**
 * The kind of database a Flyway migrator migrates, with the settings Flyway needs for it, such as how migrators take turns.
 * Each database's module provides its own, such as `FlywayDatabase.postgres` in `sql-postgres-migrator-flyway`, together with Flyway's support for that database.
 */
interface FlywayDatabase {

    /**
     * Applies this database's settings to the [configuration] of a migrator about to run, before the migrator applies its own, which win over anything set here.
     * A hook rather than a set of Flyway properties: Flyway reads the properties of a database's settings only with jackson-databind on the classpath.
     */
    fun configure(configuration: FluentConfiguration)

    companion object
}
