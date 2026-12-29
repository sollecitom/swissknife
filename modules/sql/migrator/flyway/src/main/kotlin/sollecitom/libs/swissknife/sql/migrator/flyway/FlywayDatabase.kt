package sollecitom.libs.swissknife.sql.migrator.flyway

import org.flywaydb.core.api.configuration.FluentConfiguration
import javax.sql.DataSource

/**
 * A database a Flyway migrator migrates: how to connect to it, and the settings Flyway needs for its kind, such as how migrators take turns.
 * Each kind of database has its own module providing it, together with Flyway's support for that kind, such as `FlywayDatabase.postgres(connection)` in `sql-postgres-migrator-flyway`.
 * It prints where the database is, never how to authenticate to it.
 */
interface FlywayDatabase {

    /** A new data source for this database, from which a migrator takes the connections it runs on. */
    fun dataSource(): DataSource

    /**
     * Applies this database's settings to the [configuration] of a migrator about to run, before the migrator applies its own, which win over anything set here.
     * A hook rather than a set of Flyway properties: Flyway reads the properties of a database's settings only with jackson-databind on the classpath.
     */
    fun configure(configuration: FluentConfiguration)

    companion object
}
