package sollecitom.libs.swissknife.sql.postgres.utils

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import io.r2dbc.pool.PoolingConnectionFactoryProvider.INITIAL_SIZE
import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_SIZE
import io.r2dbc.spi.ConnectionFactoryOptions.DATABASE
import io.r2dbc.spi.R2dbcTimeoutException
import io.r2dbc.spi.Wrapped
import kotlinx.coroutines.coroutineScope
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.springframework.r2dbc.core.DatabaseClient
import reactor.core.publisher.Mono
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
import sollecitom.libs.swissknife.sql.reactive.utils.newClientOptions
import sollecitom.libs.swissknife.sql.reactive.utils.shutdown
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.URI
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlin.time.toJavaDuration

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
    fun `checking the readiness of a client whose configured pool has no free connection`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI, configuration.poolMaximumSize to "1")
        val client = configuration.newClient(environment).withReadinessCheck()
        val onlyConnection = Mono.from(client.value.connectionFactory.create()).block()!!

        try {
            val readiness = client.checkReadiness(timeout = READINESS_TIMEOUT)

            assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>().prop(ReadinessCheckResult.Failed::reason).contains(READINESS_TIMEOUT.toString())
        } finally {
            Mono.from(onlyConnection.close()).block()
            stopAll { client.shutdown() }
        }
    }

    @Test
    fun `getting a connection from a client whose configured pool has no free connection`() = test {

        val environment = environment(postgres.connectionOptions().schemeLessURI, configuration.poolMaximumSize to "1", configuration.poolAcquireTimeout to ACQUIRE_TIMEOUT.toString())
        val client = configuration.newClient(environment)
        val onlyConnection = Mono.from(client.connectionFactory.create()).block()!!

        try {
            val (attempt, waited) = measureTimedValue { runCatching { Mono.from(client.connectionFactory.create()).block() } }

            assertThat(attempt).failedThrowing<R2dbcTimeoutException>()
            assertThat(waited).isLessThan(SHORTER_THAN_THE_DEFAULT_ACQUIRE_TIMEOUT)
        } finally {
            Mono.from(onlyConnection.close()).block()
            stopAll { client.shutdown() }
        }
    }

    @Test
    fun `getting a connection from a client whose customizer sets only the pool's maximum size`() = test {

        val environment = environment(postgres.connectionOptions().schemeLessURI, configuration.poolMaximumSize to "10", configuration.poolAcquireTimeout to ACQUIRE_TIMEOUT.toString())
        val client = configuration.newClient(environment) { option(MAX_SIZE, 1) }
        val onlyConnection = Mono.from(client.connectionFactory.create()).block()!!

        try {
            val attempt = runCatching { Mono.from(client.connectionFactory.create()).block() }

            assertThat(attempt).failedThrowing<R2dbcTimeoutException>()
        } finally {
            Mono.from(onlyConnection.close()).block()
            stopAll { client.shutdown() }
        }
    }

    @Test
    fun `creating a client whose customizer makes its pool start empty`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI)

        val readiness = configuration.newClient(environment) { option(INITIAL_SIZE, 0) }.withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client whose customizer sets only an initial size above the pool's default maximum`() = test {

        val environment = environment(connectionUrl = postgres.connectionOptions().schemeLessURI)

        val readiness = configuration.newClient(environment) { option(INITIAL_SIZE, LARGE_INITIAL_SIZE) }.withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client whose connection URL sets only an initial size above the pool's default maximum`() = test {

        val environment = environment(connectionUrl = URI("${postgres.connectionOptions().schemeLessURI}?initialSize=$LARGE_INITIAL_SIZE"))

        val readiness = configuration.newClient(environment).withReadinessCheck().checkReadinessAndShutdown()

        assertThat(readiness).isEqualTo(ReadinessCheckResult.Passed)
    }

    @Test
    fun `creating a client from an environment that sets its connection timeout`() = test {

        val environment = environment(connectionUrl = URI(UNREACHABLE_DATABASE_URL), configuration.connectionTimeout to CONNECTION_TIMEOUT.toString())

        val client = configuration.newClient(environment)

        try {
            assertThat(client.driverConnectTimeout()).isEqualTo(CONNECTION_TIMEOUT.toJavaDuration())
        } finally {
            stopAll { client.shutdown() }
        }
    }

    @Test
    fun `reading the options of a client from an environment that leaves the pool's maximum size unset`() {

        val environment = environment(connectionUrl = URI(UNREACHABLE_DATABASE_URL))

        val options = configuration.newClientOptions(environment)

        assertThat(options.hasOption(MAX_SIZE)).isFalse()
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()

    // The Postgres driver keeps the connection timeout it was configured with only internally, so it's read from there.
    private fun DatabaseClient.driverConnectTimeout(): java.time.Duration {

        val driver = (connectionFactory as Wrapped<*>).unwrap()!!
        val configuration = driver.javaClass.getDeclaredField("configuration").apply { isAccessible = true }.get(driver)
        return configuration.javaClass.getDeclaredMethod("getConnectTimeout").apply { isAccessible = true }.invoke(configuration) as java.time.Duration
    }

    private fun environment(connectionUrl: URI, vararg settings: Pair<Key<*>, String>) = Environment.from(mapOf(configuration.url to connectionUrl.toString(), configuration.username to postgres.username, configuration.password to postgres.password, *settings))

    private suspend fun ClientAndCheck<DatabaseClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness(timeout = LONG_ENOUGH) }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // No database of this name exists, so a client connecting to it is never ready.
        const val MISSING_DATABASE = "missing"

        // Nothing listens on port 1, so a client connecting there is never ready.
        const val UNREACHABLE_DATABASE_URL = "postgresql://localhost:1/database"

        // Longer than a check of a running database takes, so only the check's own result decides.
        val LONG_ENOUGH = 10.seconds

        // How long a check that doesn't answer runs before it counts as failed: short, so the tests are quick.
        val READINESS_TIMEOUT = 1.seconds

        // How long a caller waits for a free pooled connection: far below the default, so the test is quick.
        val ACQUIRE_TIMEOUT = 1.seconds

        // Above the configured acquire timeout and below the default one, so a caller failing within it was bounded by the configured one.
        val SHORTER_THAN_THE_DEFAULT_ACQUIRE_TIMEOUT = 5.seconds

        // A connection timeout other than the default, so seeing it in the driver shows the setting reached it.
        val CONNECTION_TIMEOUT = 3.seconds

        // Above the 10 connections a pool takes as its maximum unless told otherwise.
        const val LARGE_INITIAL_SIZE = 20
    }
}
