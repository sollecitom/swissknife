package sollecitom.libs.swissknife.sql.migrator.flyway

import assertk.assertThat
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.flywaydb.core.api.FlywayException
import org.flywaydb.core.api.configuration.FluentConfiguration
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.sql.postgres.migrator.flyway.postgres
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.URI
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures

/*
 * These tests run on Postgres, so this module's tests depend on sql-postgres-migrator-flyway, which depends on this module: a cycle in test scope only.
 * They stay here because two of them build the migrator through its internal constructor, to wait less for the lock than callers can, and only this module's tests can reach it.
 */
@TestInstance(PER_CLASS)
class FlywayDatabaseMigratorTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val databasesCreated = AtomicInteger()

    @Test
    fun `attempting to create a migrator with no locations`() {

        val attempt = catchingFailures { SqlDatabaseMigrator.flyway(FlywayDatabase.postgres(postgres.resolvedConnection(MIGRATOR, defaultSslMode = PostgresSslMode.Prefer)), locations = emptySet()) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `applying migrations with a database whose settings switch off the migrator's checks`() = test {

        val misnamed = "V1_create_greetings.sql"

        val attempt = suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(SwitchingOffTheChecks(newDatabase().migrated(MIGRATOR)), locations = setOf("classpath:database/misnamed-migrations")) }

        assertThat(attempt).failedThrowing<FlywayException>().messageContains(misnamed)
    }

    // The wait is fixed for callers; the migrator's constructor takes it so this test can use one shorter than the test's own timeout.
    @Test
    fun `waiting for the migrations lock longer than the migrator's wait`() = test(timeout = LONG_ENOUGH) {

        val database = newDatabase()
        connect(database).use { gate ->
            gate.createStatement().use { it.execute("SELECT pg_advisory_lock($GATE_LOCK_KEY)") }
            val holder = async(Dispatchers.IO) { suspendCatchingFailures { migrator(database, applicationName = HOLDER, lockWait = LONG_ENOUGH).use { it.applyMigrations() } } }
            awaitUntil { isWaitingAtTheGate(database, HOLDER) }

            val attempt = suspendCatchingFailures { migrator(database, applicationName = WAITER, lockWait = SHORT_WAIT).use { it.applyMigrations() } }
            val lockStillHeld = isWaitingAtTheGate(database, HOLDER)
            gate.close()
            holder.await()

            assertThat(attempt).failedThrowing<FlywayException>().messageContains("lock")
            assertThat(lockStillHeld).isTrue()
        }
    }

    @Test
    fun `cancelling a migrator waiting for the migrations lock`() = test(timeout = LONG_ENOUGH) {

        val database = newDatabase()
        connect(database).use { gate ->
            gate.createStatement().use { it.execute("SELECT pg_advisory_lock($GATE_LOCK_KEY)") }
            val holder = async(Dispatchers.IO) { suspendCatchingFailures { migrator(database, applicationName = HOLDER, lockWait = LONG_ENOUGH).use { it.applyMigrations() } } }
            awaitUntil { isWaitingAtTheGate(database, HOLDER) }
            val waiter = async(Dispatchers.IO) { migrator(database, applicationName = WAITER, lockWait = FlywayDatabaseMigrator.LOCK_WAIT).use { it.applyMigrations() } }
            awaitUntil { isWaitingForTheMigrationsLock(database, WAITER) }

            waiter.cancel()
            waiter.join()
            val lockStillHeld = isWaitingAtTheGate(database, HOLDER)
            gate.close()
            holder.await()

            assertThat(waiter.isCancelled).isTrue()
            assertThat(lockStillHeld).isTrue()
        }
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()

    // A database of its own, so each test starts with no schema history.
    private fun newDatabase(): SqlConnectionOptions {

        val name = "migrated_${databasesCreated.incrementAndGet()}"
        connect(postgres.connectionOptions()).use { connection -> connection.createStatement().use { it.execute("CREATE DATABASE $name") } }
        return postgres.connectionOptions().copy(schemeLessURI = URI.create("postgresql://${postgres.host}:${postgres.getMappedPort(PostgresDockerContainer.PORT)}/$name"))
    }

    private fun migrator(database: SqlConnectionOptions, applicationName: String, lockWait: Duration) = FlywayDatabaseMigrator(database.migrated(Name(applicationName)), setOf(GATED_MIGRATIONS), lockWait)

    private fun SqlConnectionOptions.migrated(applicationName: Name) = FlywayDatabase.postgres(postgres.resolvedConnection(applicationName, defaultSslMode = PostgresSslMode.Prefer, options = this))

    private fun isWaitingAtTheGate(database: SqlConnectionOptions, applicationName: String): Boolean = connect(database).use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid WHERE a.application_name = '$applicationName' AND l.locktype = 'advisory' AND NOT l.granted AND l.objid = $GATE_LOCK_KEY").use { it.next(); it.getLong(1) > 0 }
        }
    }

    // Flyway tries the lock once a second; between tries, its session's last statement is the try.
    private fun isWaitingForTheMigrationsLock(database: SqlConnectionOptions, applicationName: String): Boolean = connect(database).use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM pg_stat_activity WHERE application_name = '$applicationName' AND query LIKE 'SELECT pg_try_advisory%'").use { it.next(); it.getLong(1) > 0 }
        }
    }

    private fun connect(database: SqlConnectionOptions): Connection = DriverManager.getConnection(database.jdbcURI.toString(), database.user.value, database.password.value)

    private suspend fun awaitUntil(condition: () -> Boolean) {

        while (!condition()) {
            delay(50.milliseconds)
        }
    }

    // A database whose settings undo what the migrator checks, as a database's module might by mistake.
    private class SwitchingOffTheChecks(private val postgres: FlywayDatabase) : FlywayDatabase by postgres {

        override fun configure(configuration: FluentConfiguration) {

            postgres.configure(configuration)
            configuration.validateMigrationNaming(false)
            configuration.failOnMissingLocations(false)
            configuration.placeholderReplacement(true)
        }
    }

    private companion object {
        private const val GATED_MIGRATIONS = "classpath:database/gated-migrations"
        // The advisory lock the gated migration waits on: the key in its statement.
        private const val GATE_LOCK_KEY = 4242
        private val MIGRATOR = Name("migrator")
        private const val HOLDER = "lock_holder"
        private const val WAITER = "lock_waiter"
        private val SHORT_WAIT = 2.seconds
        // Longer than the short wait, and shorter than Flyway's own default of 50 tries, so a wait the migrator doesn't apply fails the test.
        private val LONG_ENOUGH = 30.seconds
    }
}
