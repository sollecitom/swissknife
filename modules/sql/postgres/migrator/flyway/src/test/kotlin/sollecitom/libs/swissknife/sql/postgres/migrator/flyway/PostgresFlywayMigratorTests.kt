package sollecitom.libs.swissknife.sql.postgres.migrator.flyway

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isLessThan
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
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
import sollecitom.libs.swissknife.sql.migrator.flyway.FlywayDatabase
import sollecitom.libs.swissknife.sql.migrator.flyway.applyFlywayMigrations
import sollecitom.libs.swissknife.sql.migrator.flyway.flyway
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionConfiguration
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures

@TestInstance(PER_CLASS)
class PostgresFlywayMigratorTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val databasesCreated = AtomicInteger()

    @Test
    suspend fun `applying migrations more than once`() {

        val database = newDatabase()
        val migrator = SqlDatabaseMigrator.flyway(database.migrated())
        migrator.applyMigrations()

        val secondRun = suspendCatchingFailures { migrator.applyMigrations() }

        assertThat(secondRun).isSuccess()
        assertThat(database.hasTable("greetings")).isTrue()
    }

    @Test
    suspend fun `stopping a migrator that never ran`() {

        val unreachable = SqlConnectionOptions(URI.create("postgresql://localhost:1/nowhere"), Name("user"), Password("password"))
        val migrator = SqlDatabaseMigrator.flyway(FlywayDatabase.postgres(ResolvedPostgresConnection.of(unreachable, applicationName = Name(FIRST_MIGRATOR), defaultSslMode = PostgresSslMode.Prefer)))

        val result = suspendCatchingFailures { migrator.stop() }

        assertThat(result).isSuccess()
    }

    @Test
    suspend fun `using the schema as a user created to read and write data`() {

        SqlDatabaseMigrator.applyFlywayMigrations(postgres.connectionOptions().migrated())
        val options = postgres.createUser(Name("restricted_user"), Password("restricted-password"))

        DriverManager.getConnection(options.jdbcURI.toString(), options.user.value, options.password.value).use { connection ->
            connection.createStatement().use { it.executeUpdate("INSERT INTO greetings (text) VALUES ('hello')") }
            val count = connection.createStatement().use { statement -> statement.executeQuery("SELECT COUNT(*) FROM greetings WHERE text = 'hello'").use { it.next(); it.getLong(1) } }
            val ddl = suspendCatchingFailures { connection.createStatement().use { it.execute("CREATE TABLE forbidden (id INT)") } }

            assertThat(count).isEqualTo(1L)
            assertThat(ddl).failedThrowing<SQLException>()
        }
    }

    @Test
    suspend fun `applying migrations from a location that doesn't exist`() {

        val missing = "classpath:database/nowhere"

        val attempt = suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(newDatabase().migrated(), locations = setOf(missing)) }

        assertThat(attempt).failedThrowing<FlywayException>().messageContains(missing)
    }

    @Test
    suspend fun `applying a migration whose file name doesn't follow the naming convention`() {

        val misnamed = "V1_create_greetings.sql"

        val attempt = suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(newDatabase().migrated(), locations = setOf("classpath:database/misnamed-migrations")) }

        assertThat(attempt).failedThrowing<FlywayException>().messageContains(misnamed)
    }

    @Test
    suspend fun `applying migrations from two locations whose versions interleave`() {

        val database = newDatabase()
        val locations = setOf("classpath:database/interleaved-migrations/odd", "classpath:database/interleaved-migrations/even")

        SqlDatabaseMigrator.applyFlywayMigrations(database.migrated(), locations)

        assertThat(database.integers("SELECT version FROM steps ORDER BY id")).containsExactly(2L, 3L, 4L)
    }

    @Test
    suspend fun `applying a migration holding text that looks like a placeholder`() {

        val database = newDatabase()

        val attempt = suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(database.migrated(), locations = setOf("classpath:database/placeholder-like-migrations")) }

        assertThat(attempt).isSuccess()
        assertThat(database.text("SELECT text FROM templates")).isEqualTo("Hello, \${name}")
    }

    @Test
    suspend fun `applying a migration that creates an index concurrently`(): Unit = withTimeout(LONG_ENOUGH) {

        val database = newDatabase()

        val attempt = database.endingSessionsOf(FIRST_MIGRATOR) { async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(CONCURRENT_INDEX_MIGRATIONS, applicationName = FIRST_MIGRATOR) } }.await() }

        assertThat(attempt).isSuccess()
        assertThat(database.isValidIndex("greetings_by_text")).isTrue()
    }

    @Test
    suspend fun `applying a migration that outlasts the response timeout`() {

        val attempt = suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(newDatabase().migrated(), locations = setOf(SLOW_MIGRATIONS)) }

        assertThat(attempt).isSuccess()
    }

    // A server that accepts the connection and never answers, as a host that stopped responding does.
    @Test
    suspend fun `applying migrations to a database that never answers`() {

        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { silent ->
            val database = postgres.connectionOptions().copy(schemeLessURI = URI.create("postgresql://${silent.inetAddress.hostAddress}:${silent.localPort}/silent"))

            val (attempt, took) = measureTimedValue { suspendCatchingFailures { SqlDatabaseMigrator.applyFlywayMigrations(database.migrated()) } }

            assertThat(attempt).failedThrowing<FlywayException>()
            assertThat(took).isLessThan(PostgresConnectionConfiguration.defaultLoginTimeout)
        }
    }

    @Test
    fun `looking for Flyway's CockroachDB support, which also claims Postgres URLs`() {

        val lookup = catchingFailures { Class.forName(COCKROACH_DATABASE_TYPE) }

        assertThat(lookup).failedThrowing<ClassNotFoundException>()
    }

    @Nested
    inner class Locking {

        @Test
        suspend fun `two migrators applying the same migrations at once`(): Unit = withTimeout(LONG_ENOUGH) {

            val database = newDatabase()
            database.withClosedGate(BODY_GATE_LOCK_KEY) { gate ->
                val first = async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(BODY_GATED_MIGRATIONS, applicationName = FIRST_MIGRATOR) } }
                awaitUntil { database.isWaitingAtTheGate(FIRST_MIGRATOR, BODY_GATE_LOCK_KEY) }
                val second = async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(BODY_GATED_MIGRATIONS, applicationName = SECOND_MIGRATOR) } }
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
        suspend fun `a migrator dying while it holds the lock`(): Unit = withTimeout(LONG_ENOUGH) {

            val database = newDatabase()
            database.withClosedGate(BODY_GATE_LOCK_KEY) { gate ->
                val dying = async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(BODY_GATED_MIGRATIONS, applicationName = FIRST_MIGRATOR) } }
                awaitUntil { database.isWaitingAtTheGate(FIRST_MIGRATOR, BODY_GATE_LOCK_KEY) }
                val next = async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(BODY_GATED_MIGRATIONS, applicationName = SECOND_MIGRATOR) } }
                awaitUntil { database.isWaitingForTheMigrationsLock(SECOND_MIGRATOR) }

                database.terminateSessionsOf(FIRST_MIGRATOR)
                awaitUntil { database.isWaitingAtTheGate(SECOND_MIGRATOR, BODY_GATE_LOCK_KEY) }
                gate.close()
                val dyingOutcome = dying.await()
                val nextOutcome = next.await()

                assertThat(dyingOutcome).isFailure()
                assertThat(nextOutcome).isSuccess()
                assertThat(database.migrationRuns()).isEqualTo(1L)
            }
        }

        @Test
        suspend fun `ending the migrator holding the lock while its migration commits`(): Unit = withTimeout(LONG_ENOUGH) {

            val database = newDatabase()
            database.withClosedGate(COMMIT_GATE_LOCK_KEY) { gate ->
                val ended = async(Dispatchers.IO) { suspendCatchingFailures { database.applyMigrations(COMMIT_GATED_MIGRATIONS, applicationName = FIRST_MIGRATOR) } }
                awaitUntil { database.isWaitingAtTheGate(FIRST_MIGRATOR, COMMIT_GATE_LOCK_KEY) }
                database.endTheMigrationsLockHolder(FIRST_MIGRATOR)
                gate.close()
                ended.await()
            }

            val next = suspendCatchingFailures { database.applyMigrations(COMMIT_GATED_MIGRATIONS, applicationName = SECOND_MIGRATOR) }

            assertThat(next).isSuccess()
            assertThat(database.migrationRuns()).isEqualTo(1L)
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

    private fun SqlConnectionOptions.migrated(applicationName: String = FIRST_MIGRATOR) = FlywayDatabase.postgres(postgres.resolvedConnection(Name(applicationName), defaultSslMode = PostgresSslMode.Prefer, options = this))

    private suspend fun SqlConnectionOptions.applyMigrations(location: String, applicationName: String) = SqlDatabaseMigrator.applyFlywayMigrations(migrated(applicationName), locations = setOf(location))

    /*
     * Runs [action] while a gated migration waits at the gate whose lock is [key]: a connection holding that lock, which closing opens.
     * The gate also opens when the action fails or times out, so migrators blocked behind it finish, and the test fails instead of hanging.
     */
    private suspend fun SqlConnectionOptions.withClosedGate(key: Int, action: suspend (gate: Connection) -> Unit) = connect().use { gate ->
        gate.createStatement().use { it.execute("SELECT pg_advisory_lock($key)") }
        action(gate)
    }

    // Ends the sessions of [applicationName] once [action] returns or fails, so a migrator stuck in the database finishes, and the test fails instead of hanging.
    private suspend fun <RESULT> SqlConnectionOptions.endingSessionsOf(applicationName: String, action: suspend () -> RESULT): RESULT = try {
        action()
    } finally {
        terminateSessionsOf(applicationName)
    }

    private fun SqlConnectionOptions.isWaitingAtTheGate(applicationName: String, key: Int) = count("SELECT COUNT(*) FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid WHERE a.application_name = '$applicationName' AND l.locktype = 'advisory' AND NOT l.granted AND l.objid = $key") > 0

    // Flyway tries the lock once a second; between tries, its session's last statement is the try.
    private fun SqlConnectionOptions.isWaitingForTheMigrationsLock(applicationName: String) = count("SELECT COUNT(*) FROM pg_stat_activity WHERE application_name = '$applicationName' AND query LIKE 'SELECT pg_try_advisory%'") > 0

    // Ends the session of [applicationName] holding the migrations lock, the one advisory lock it holds that isn't a gate's, and waits until it's gone.
    private suspend fun SqlConnectionOptions.endTheMigrationsLockHolder(applicationName: String) {

        val holder = count("SELECT l.pid FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid WHERE a.application_name = '$applicationName' AND l.locktype = 'advisory' AND l.granted AND l.objid NOT IN ($BODY_GATE_LOCK_KEY, $COMMIT_GATE_LOCK_KEY)")
        count("SELECT COUNT(pg_terminate_backend($holder))")
        awaitUntil { count("SELECT COUNT(*) FROM pg_stat_activity WHERE pid = $holder") == 0L }
    }

    private fun SqlConnectionOptions.terminateSessionsOf(applicationName: String) = count("SELECT COUNT(pg_terminate_backend(pid)) FROM pg_stat_activity WHERE application_name = '$applicationName'")

    private fun SqlConnectionOptions.migrationRuns() = count("SELECT COUNT(*) FROM migration_runs")

    private fun SqlConnectionOptions.hasTable(name: String) = text("SELECT to_regclass('$name')") != null

    private fun SqlConnectionOptions.isValidIndex(name: String) = text("SELECT indisvalid FROM pg_index WHERE indexrelid = '$name'::regclass") == "t"

    private fun SqlConnectionOptions.count(query: String): Long = integers(query).single()

    private fun SqlConnectionOptions.integers(query: String): List<Long> = connect().use { connection -> connection.createStatement().use { statement -> statement.executeQuery(query).use { generateSequence { if (it.next()) it.getLong(1) else null }.toList() } } }

    private fun SqlConnectionOptions.text(query: String): String? = connect().use { connection -> connection.createStatement().use { statement -> statement.executeQuery(query).use { it.next(); it.getString(1) } } }

    private fun SqlConnectionOptions.connect(): Connection = DriverManager.getConnection(jdbcURI.toString(), user.value, password.value)

    private suspend fun awaitUntil(condition: () -> Boolean) {

        while (!condition()) {
            delay(50.milliseconds)
        }
    }

    private companion object {
        private const val BODY_GATED_MIGRATIONS = "classpath:database/gated-migrations"
        private const val COMMIT_GATED_MIGRATIONS = "classpath:database/commit-gated-migrations"
        private const val CONCURRENT_INDEX_MIGRATIONS = "classpath:database/concurrent-index-migrations"
        private const val SLOW_MIGRATIONS = "classpath:database/slow-migrations"
        // The advisory locks the gated migrations wait on: the keys in their statements.
        private const val BODY_GATE_LOCK_KEY = 4242
        private const val COMMIT_GATE_LOCK_KEY = 4243
        private const val FIRST_MIGRATOR = "first_migrator"
        private const val SECOND_MIGRATOR = "second_migrator"
        // The database type in the flyway-database-cockroachdb jar.
        private const val COCKROACH_DATABASE_TYPE = "org.flywaydb.database.cockroachdb.CockroachDBDatabaseType"
        // Two migrations in turn, and the second migrator's retries, which come a second apart.
        private val LONG_ENOUGH = 60.seconds
    }
}
