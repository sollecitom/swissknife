package sollecitom.libs.swissknife.sql.postgres.migrator.flyway

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isSuccess
import assertk.assertions.messageContains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.migrator.domain.SqlDatabaseMigrator
import sollecitom.libs.swissknife.sql.migrator.flyway.applyFlywayMigrations
import sollecitom.libs.swissknife.sql.migrator.flyway.flyway
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.URI
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class FlywayDatabaseMigratorTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val databasesCreated = AtomicInteger()

    @Test
    fun `applying migrations more than once`() = test {

        val migrator = SqlDatabaseMigrator.flyway(newDatabase())
        migrator.applyMigrations()

        val secondRun = runCatching { migrator.applyMigrations() }

        assertThat(secondRun).isSuccess()
    }

    @Test
    fun `stopping a migrator that never ran`() = test {

        val unreachable = SqlConnectionOptions(URI.create("postgresql://localhost:1/nowhere"), Name("user"), Password("password"))
        val migrator = SqlDatabaseMigrator.flyway(unreachable)

        val result = runCatching { migrator.stop() }

        assertThat(result).isSuccess()
    }

    @Test
    fun `using the schema as a user created to read and write data`() = test {

        SqlDatabaseMigrator.applyFlywayMigrations(postgres.connectionOptions())
        val options = postgres.createUser(Name("restricted_user"), Password("restricted-password"))

        DriverManager.getConnection(options.jdbcURI.toString(), options.user.value, options.password.value).use { connection ->
            connection.createStatement().use { it.executeUpdate("INSERT INTO greetings (text) VALUES ('hello')") }
            val count = connection.createStatement().use { statement -> statement.executeQuery("SELECT COUNT(*) FROM greetings WHERE text = 'hello'").use { it.next(); it.getLong(1) } }
            val ddl = runCatching { connection.createStatement().use { it.execute("CREATE TABLE forbidden (id INT)") } }

            assertThat(count).isEqualTo(1L)
            assertThat(ddl).failedThrowing<SQLException>()
        }
    }

    @Test
    fun `applying migrations from a location that doesn't exist`() = test {

        val missing = "classpath:database/nowhere"

        val attempt = runCatching { SqlDatabaseMigrator.applyFlywayMigrations(newDatabase(), locations = setOf(missing)) }

        assertThat(attempt).failedThrowing<FlywayException>().messageContains(missing)
    }

    @Test
    fun `applying a migration whose file name doesn't follow the naming convention`() = test {

        val misnamed = "V1_create_greetings.sql"

        val attempt = runCatching { SqlDatabaseMigrator.applyFlywayMigrations(newDatabase(), locations = setOf("classpath:database/misnamed-migrations")) }

        assertThat(attempt).failedThrowing<FlywayException>().messageContains(misnamed)
    }

    @Nested
    inner class Locking {

        @Test
        fun `two migrators applying the same migrations at once`() = test(timeout = LONG_ENOUGH) {

            val database = newDatabase()
            database.withClosedGate { gate ->
                val first = async(Dispatchers.IO) { runCatching { database.applyGatedMigrations(applicationName = FIRST_MIGRATOR) } }
                awaitUntil { database.isWaitingAtTheGate(FIRST_MIGRATOR) }
                val second = async(Dispatchers.IO) { runCatching { database.applyGatedMigrations(applicationName = SECOND_MIGRATOR) } }
                awaitUntil { database.isWaitingForTheMigrationsLock(SECOND_MIGRATOR) }

                gate.close()
                val firstOutcome = first.await()
                val secondOutcome = second.await()

                assertThat(firstOutcome).isSuccess()
                assertThat(secondOutcome).isSuccess()
                assertThat(database.migrationRuns()).isEqualTo(1L)
            }
        }

        @Test
        fun `a migrator dying while it holds the lock`() = test(timeout = LONG_ENOUGH) {

            val database = newDatabase()
            database.withClosedGate { gate ->
                val dying = async(Dispatchers.IO) { runCatching { database.applyGatedMigrations(applicationName = FIRST_MIGRATOR) } }
                awaitUntil { database.isWaitingAtTheGate(FIRST_MIGRATOR) }
                val next = async(Dispatchers.IO) { runCatching { database.applyGatedMigrations(applicationName = SECOND_MIGRATOR) } }
                awaitUntil { database.isWaitingForTheMigrationsLock(SECOND_MIGRATOR) }

                database.terminateSessionsOf(FIRST_MIGRATOR)
                awaitUntil { database.isWaitingAtTheGate(SECOND_MIGRATOR) }
                gate.close()
                val dyingOutcome = dying.await()
                val nextOutcome = next.await()

                assertThat(dyingOutcome).isFailure()
                assertThat(nextOutcome).isSuccess()
                assertThat(database.migrationRuns()).isEqualTo(1L)
            }
        }
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()

    // A database of its own, so each test starts with no schema history.
    private fun newDatabase(): SqlConnectionOptions {

        val name = "migrated_${databasesCreated.incrementAndGet()}"
        postgres.connectionOptions().connect().use { connection -> connection.createStatement().use { it.execute("CREATE DATABASE $name") } }
        return postgres.connectionOptions().inDatabase(name)
    }

    private fun SqlConnectionOptions.inDatabase(name: String) = copy(schemeLessURI = URI.create("postgresql://${postgres.host}:${postgres.getMappedPort(PostgresDockerContainer.PORT)}/$name"))

    private fun SqlConnectionOptions.withApplicationName(name: String) = copy(schemeLessURI = URI.create("$schemeLessURI?ApplicationName=$name"))

    private suspend fun SqlConnectionOptions.applyGatedMigrations(applicationName: String) = SqlDatabaseMigrator.applyFlywayMigrations(withApplicationName(applicationName), locations = setOf(GATED_MIGRATIONS))

    /*
     * Runs [action] while the gated migration waits at the gate: a connection holding the gate's lock, which closing opens.
     * The gate also opens when the action fails or times out, so migrators blocked behind it finish, and the test fails instead of hanging.
     */
    private suspend fun SqlConnectionOptions.withClosedGate(action: suspend (gate: Connection) -> Unit) = connect().use { gate ->
        gate.createStatement().use { it.execute("SELECT pg_advisory_lock($GATE_LOCK_KEY)") }
        action(gate)
    }

    private fun SqlConnectionOptions.isWaitingAtTheGate(applicationName: String) = count("SELECT COUNT(*) FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid WHERE a.application_name = '$applicationName' AND l.locktype = 'advisory' AND NOT l.granted AND l.objid = $GATE_LOCK_KEY") > 0

    // Flyway tries the lock once a second; between tries, its session's last statement is the try.
    private fun SqlConnectionOptions.isWaitingForTheMigrationsLock(applicationName: String) = count("SELECT COUNT(*) FROM pg_stat_activity WHERE application_name = '$applicationName' AND query LIKE 'SELECT pg_try_advisory%'") > 0

    private fun SqlConnectionOptions.terminateSessionsOf(applicationName: String) = count("SELECT COUNT(pg_terminate_backend(pid)) FROM pg_stat_activity WHERE application_name = '$applicationName'")

    private fun SqlConnectionOptions.migrationRuns() = count("SELECT COUNT(*) FROM migration_runs")

    private fun SqlConnectionOptions.count(query: String): Long = connect().use { connection -> connection.createStatement().use { statement -> statement.executeQuery(query).use { it.next(); it.getLong(1) } } }

    private fun SqlConnectionOptions.connect(): Connection = DriverManager.getConnection(jdbcURI.toString(), user.value, password.value)

    private suspend fun awaitUntil(condition: () -> Boolean) {

        while (!condition()) {
            delay(50.milliseconds)
        }
    }

    private companion object {
        private const val GATED_MIGRATIONS = "classpath:database/gated-migrations"
        // The advisory lock the gated migration waits on: the key in its last statement.
        private const val GATE_LOCK_KEY = 4242
        private const val FIRST_MIGRATOR = "first_migrator"
        private const val SECOND_MIGRATOR = "second_migrator"
        // Two migrations in turn, and the second migrator's retries, which come a second apart.
        private val LONG_ENOUGH = 60.seconds
    }
}
