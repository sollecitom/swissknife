package sollecitom.libs.swissknife.sql.postgres.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isNotInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSameInstanceAs
import io.r2dbc.spi.ConnectionFactoryOptions.DATABASE
import kotlinx.coroutines.coroutineScope
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.sql.reactive.utils.newClient
import sollecitom.libs.swissknife.sql.reactive.utils.shutdown
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import org.springframework.r2dbc.core.awaitOne
import reactor.core.publisher.Mono
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.measureTimedValue
import java.net.URI
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PostgresClientAndCheckTests : LifecycleManager by LifecycleManager.standard {

    private val postgres = newPostgresContainer().apply { start() }
    private val configuration = SqlConnectionConfiguration(root = "postgres")

    @Test
    fun `creating a client from an environment pointing at a running database`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI)

        val readiness = configuration.newClient(environment).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client customised in code`() = test {

        val connectionUrl = postgres.connectionOptions().schemeLessURI
        val environment = environment(connectionUrl = connectionUrl.resolve(MISSING_DATABASE))

        val readiness = configuration.newClient(environment) { option(DATABASE, postgres.databaseName) }.withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `pairing a client with its readiness check`() = test {

        val client = configuration.newClient(environment(connectionUrl = postgres.connectionOptions().schemeLessURI))

        val paired = client.withReadinessCheck()

        assertThat(paired.value).isSameInstanceAs(client)
        assertThat(paired.checkReadinessAndShutdown()).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `a client of a database that doesn't exist isn't ready`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI.resolve(MISSING_DATABASE))

        val readiness = configuration.newClient(environment).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @Test
    fun `a closed client isn't ready`() = test {

        val client = configuration.newClient(environment(connectionUrl = postgres.connectionOptions().schemeLessURI))
        stopAll { client.shutdown() }

        val readiness = client.withReadinessCheck().checkReadiness(timeout = READINESS_TIMEOUT)

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @Test
    fun `a client of an unreachable database isn't ready`() = test {

        val environment = environment(connectionUrl = URI(UNREACHABLE_DATABASE_URL))

        val readiness = configuration.newClient(environment).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>()
    }

    @Test
    fun `a client whose configured pool has no free connection isn't ready once the readiness timeout is up`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI, configuration.poolInitialSize to "1", configuration.poolMaximumSize to "1")
        val client = configuration.newClient(environment).withReadinessCheck()
        val onlyConnection = Mono.from(client.value.connectionFactory.create()).block()!!

        val readiness = client.checkReadiness(timeout = READINESS_TIMEOUT)

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Failed("Readiness check of 'Postgres' timed out after $READINESS_TIMEOUT."))
        Mono.from(onlyConnection.close()).block()
        stopAll { client.shutdown() }
    }

    @Test
    fun `a caller of a client whose pool has no free connection fails once the configured acquire timeout is up`() = test {

        val environment = environment(postgres.connectionOptions().schemeLessURI, configuration.poolInitialSize to "1", configuration.poolMaximumSize to "1", configuration.poolAcquireTimeout to ACQUIRE_TIMEOUT.toString())
        val client = configuration.newClient(environment)
        val onlyConnection = Mono.from(client.connectionFactory.create()).block()!!

        val (query, waited) = measureTimedValue { runCatching { client.sql(VALIDATION_QUERY).fetch().awaitOne() } }

        assertThat(query.exceptionOrNull()).isNotNull().isNotInstanceOf<CancellationException>()
        assertThat(waited).isLessThan(LONGER_THAN_ACQUIRE_TIMEOUT)
        Mono.from(onlyConnection.close()).block()
        stopAll { client.shutdown() }
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()

    private fun environment(connectionUrl: URI, vararg settings: Pair<Key<*>, String>) = Environment.from(mapOf(configuration.url to connectionUrl.toString(), configuration.username to postgres.username, configuration.password to postgres.password, *settings))

    private suspend fun ClientAndCheck<DatabaseClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness() }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // No database of this name exists, so a client connecting to it is never ready.
        const val MISSING_DATABASE = "missing"

        // Nothing listens on port 1, so a client connecting there is never ready.
        const val UNREACHABLE_DATABASE_URL = "postgresql://localhost:1/database"

        // How long a check that doesn't answer runs before it counts as failed: short, so the tests are quick.
        val READINESS_TIMEOUT = 1.seconds

        // How long a caller waits for a free pooled connection: short, so the test is quick.
        val ACQUIRE_TIMEOUT = 1.seconds

        // Long enough that a caller failing within it was bounded by the acquire timeout, short of the test's own timeout, so a caller waiting for ever fails here.
        val LONGER_THAN_ACQUIRE_TIMEOUT = 10.seconds

        // Any query: the caller fails getting a connection, before it runs.
        const val VALIDATION_QUERY = "SELECT 1"
    }
}
