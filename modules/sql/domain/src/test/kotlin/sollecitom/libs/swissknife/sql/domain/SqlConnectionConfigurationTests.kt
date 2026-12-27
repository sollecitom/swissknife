package sollecitom.libs.swissknife.sql.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.messageContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class SqlConnectionConfigurationTests {

    private val configuration = SqlConnectionConfiguration(root = "postgres")

    @Test
    fun `reading the client settings from an environment that sets only the connection options`() {

        val settings = configuration.clientSettings(environment())

        assertThat(settings).isEqualTo(
            SqlClientSettings(
                connectionOptions = connectionOptions,
                connectionTimeout = SqlConnectionConfiguration.defaultConnectionTimeout,
                poolInitialSize = SqlConnectionConfiguration.defaultPoolInitialSize,
                poolMaximumSize = SqlConnectionConfiguration.defaultPoolMaximumSize,
                poolAcquireTimeout = SqlConnectionConfiguration.defaultPoolAcquireTimeout,
                poolMaximumIdleTime = SqlConnectionConfiguration.defaultPoolMaximumIdleTime,
            )
        )
    }

    @Test
    fun `reading client settings the environment sets`() {

        val environment = environment(
            configuration.connectionTimeout.environmentName to "5s",
            configuration.poolInitialSize.environmentName to "2",
            configuration.poolMaximumSize.environmentName to "4",
            configuration.poolAcquireTimeout.environmentName to "3s",
            configuration.poolMaximumIdleTime.environmentName to "10m",
        )

        val settings = configuration.clientSettings(environment)

        assertThat(settings).isEqualTo(SqlClientSettings(connectionOptions, connectionTimeout = 5.seconds, poolInitialSize = 2, poolMaximumSize = 4, poolAcquireTimeout = 3.seconds, poolMaximumIdleTime = 10.minutes))
    }

    @Test
    fun `an initial pool size above the maximum is refused`() {

        val environment = environment(configuration.poolInitialSize.environmentName to "5", configuration.poolMaximumSize.environmentName to "4")

        val reading = runCatching { configuration.clientSettings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres.pool.initial.size' must be at most 'postgres.pool.maximum.size'")
    }

    @Test
    fun `every problem is named at once`() {

        val environment = Environment.from(configuration.connectionTimeout.environmentName to "30", configuration.poolMaximumSize.environmentName to "0", configuration.poolAcquireTimeout.environmentName to "0s", "POSTGRES_POOL_MAXIMUM_SIZES" to "4")

        val reading = runCatching { configuration.clientSettings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("missing configuration value for 'postgres.connection.url'")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("invalid configuration value for 'postgres.connection.timeout'")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres.pool.maximum.size' must be positive but was 0")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres.pool.acquire.timeout' must be positive but was 0s")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres-pool-maximum-sizes' names no setting under 'postgres'")
    }

    @Test
    fun `reading the connection options alone refuses a key under the root that names no setting`() {

        val environment = environment("POSTGRES_USER" to "inherited")

        val reading = runCatching { configuration.options(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres-user' names no setting under 'postgres'")
    }

    private fun environment(vararg entries: Pair<String, String>) = Environment.from(
        configuration.url.environmentName to CONNECTION_URL,
        configuration.username.environmentName to USERNAME,
        configuration.password.environmentName to PASSWORD,
        *entries,
    )

    private val connectionOptions = SqlConnectionOptions(schemeLessURI = URI(CONNECTION_URL), user = Name(USERNAME), password = Password(PASSWORD))

    private companion object {
        // Any connection options: reading the settings never connects.
        const val CONNECTION_URL = "postgresql://localhost:5432/database"
        const val USERNAME = "user"
        const val PASSWORD = "password"
    }
}
