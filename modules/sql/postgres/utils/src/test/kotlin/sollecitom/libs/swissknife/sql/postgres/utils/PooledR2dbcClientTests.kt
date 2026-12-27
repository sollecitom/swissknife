package sollecitom.libs.swissknife.sql.postgres.utils

import assertk.assertThat
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import io.r2dbc.pool.ConnectionPool
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.reactive.utils.shutdown
import sollecitom.libs.swissknife.sql.reactive.utils.createPooledR2dbcClient
import java.net.URI

@TestInstance(PER_CLASS)
class PooledR2dbcClientTests : LifecycleManager by LifecycleManager.standard {

    private val options = SqlConnectionOptions(schemeLessURI = URI("postgresql://localhost:5432/mydb"), user = Name("admin"), password = Password("secret"))

    @Test
    fun `a pooled client connects through a connection pool`() = runTest {

        val client = options.createPooledR2dbcClient()

        assertThat(client.connectionFactory).isInstanceOf<ConnectionPool>()
        stopAll { client.shutdown() }
    }

    @Test
    fun `shutting down a pooled client`() = runTest {

        val client = options.createPooledR2dbcClient()

        stopAll { client.shutdown() }

        assertThat((client.connectionFactory as ConnectionPool).isDisposed).isTrue()
    }

    @Test
    fun `shutting down a client held with its readiness check`() = runTest {

        val configuration = SqlConnectionConfiguration(root = "postgres")
        val environment = Environment.from(mapOf(configuration.url to options.schemeLessURI.toString(), configuration.username to options.user.value, configuration.password to options.password.value))
        val client = ClientAndCheck.postgresClient(environment, configuration = configuration)

        val (_, logs) = withCapturedLogs(loggerName = DatabaseClient::class.java.name) { stopAll { client.shutdown() } }

        assertThat((client.value.connectionFactory as ConnectionPool).isDisposed).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }
}
