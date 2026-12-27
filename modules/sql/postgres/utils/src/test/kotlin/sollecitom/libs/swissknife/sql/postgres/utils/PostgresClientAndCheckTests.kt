package sollecitom.libs.swissknife.sql.postgres.utils

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import io.r2dbc.spi.ConnectionFactoryOptions.DATABASE
import kotlinx.coroutines.coroutineScope
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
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
import java.net.URI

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

    @AfterAll
    fun stopPostgres() = postgres.stop()

    private fun environment(connectionUrl: URI) = Environment.from(mapOf(configuration.url to connectionUrl.toString(), configuration.username to postgres.username, configuration.password to postgres.password))

    private suspend fun ClientAndCheck<DatabaseClient>.checkReadinessAndShutdown() = coroutineScope { checkReadiness() }.also { stopAll { this@checkReadinessAndShutdown.shutdown() } }

    private companion object {
        // No database of this name exists, so a client connecting to it is never ready.
        const val MISSING_DATABASE = "missing"
    }
}
