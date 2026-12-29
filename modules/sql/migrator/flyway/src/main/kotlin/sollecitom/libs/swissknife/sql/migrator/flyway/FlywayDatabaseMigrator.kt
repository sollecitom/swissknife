package sollecitom.libs.swissknife.sql.migrator.flyway

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.FlywayException
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * A migrator applying the versioned SQL migrations found at [locations] to the [database] at [connectionOptions].
 * Each location is in Flyway's form, such as `classpath:database/migrations`, and the migrations from every location run together, in the order of their versions.
 *
 * A migrator waits for another one holding the migrations lock, for up to 5 minutes each time it needs the lock. Flyway counts that wait in tries a second apart, and keeps the count in a
 * process-wide static (its `RetryStrategy`) that each run sets, so a migrator in the same process configured otherwise would change it for runs already started.
 * The holder takes the lock again within milliseconds of finishing each migration, so in practice a waiter's 5 minutes usually has to cover the holder's whole remaining run.
 *
 * Refuses an empty set of [locations] with an `IllegalArgumentException`. A failed run throws Flyway's `FlywayException`, naming what failed, including a migration file named against Flyway's convention, a location that
 * doesn't exist, and a lock not taken within the wait.
 */
fun SqlDatabaseMigrator.Companion.flyway(connectionOptions: SqlConnectionOptions, database: FlywayDatabase, locations: Set<String> = flywayDefaultLocations): SqlDatabaseMigrator = FlywayDatabaseMigrator(connectionOptions, database, locations, lockWait = FlywayDatabaseMigrator.LOCK_WAIT)

/** Applies the migrations found at [locations] to the [database] at [connectionOptions], as [flyway] describes. */
suspend fun SqlDatabaseMigrator.Companion.applyFlywayMigrations(connectionOptions: SqlConnectionOptions, database: FlywayDatabase, locations: Set<String> = flywayDefaultLocations) {

    SqlDatabaseMigrator.flyway(connectionOptions, database, locations).use { it.applyMigrations() }
}

/** Where migrations are found unless told otherwise: the `database/migrations` folder on the classpath. */
val SqlDatabaseMigrator.Companion.flywayDefaultLocations: Set<String> get() = FlywayDatabaseMigrator.defaultLocations

internal class FlywayDatabaseMigrator(private val connectionOptions: SqlConnectionOptions, private val database: FlywayDatabase, private val locations: Set<String>, private val lockWait: Duration) : SqlDatabaseMigrator {

    init {
        require(locations.isNotEmpty()) { "a migrator needs at least one location to find migrations at" }
    }

    override suspend fun applyMigrations() {

        logger.info { "Started running migrations from $locations against ${connectionOptions.location}" }
        val applied = migrateInterruptibly()
        logger.info { "Finished running migrations from $locations against ${connectionOptions.location}: $applied applied" }
    }

    override suspend fun stop() {}

    // Cancelling the caller interrupts Flyway's sleep between tries for the lock; Flyway reports the interruption as its own failure, which is read as the cancellation it is.
    private suspend fun migrateInterruptibly(): Int = try {
        runInterruptible(Dispatchers.IO) { flyway().migrate().migrationsExecuted }
    } catch (failure: FlywayException) {
        currentCoroutineContext().ensureActive()
        throw failure
    }

    private fun flyway(): Flyway {

        val configuration = Flyway.configure()
        // The database's settings come first, so the migrator's own, set next, always win.
        database.configure(configuration)
        configuration.apply {
            dataSource(connectionOptions.jdbcURI.toString(), connectionOptions.user.value, connectionOptions.password.value)
            locations(*this@FlywayDatabaseMigrator.locations.toTypedArray())
            // Flyway would otherwise skip a misnamed file or a missing location with a warning, and the run would succeed with the schema behind.
            validateMigrationNaming(true)
            failOnMissingLocations(true)
            // No migration uses placeholders, and with replacement on, a literal `${` in one would fail it.
            placeholderReplacement(false)
            lockRetryCount(lockWait.inFlywayLockTries())
        }
        return configuration.load()
    }

    companion object : Loggable() {

        internal val defaultLocations = setOf("classpath:database/migrations")

        /** How long a migrator waits for the migrations lock each time it needs it: long enough for another migrator to finish a migration. */
        internal val LOCK_WAIT = 5.minutes

        // Flyway tries the lock again once a second, a pause it doesn't let us change.
        private val FLYWAY_LOCK_RETRY_INTERVAL = 1.seconds

        private fun Duration.inFlywayLockTries(): Int = (this / FLYWAY_LOCK_RETRY_INTERVAL).toInt()
    }
}
