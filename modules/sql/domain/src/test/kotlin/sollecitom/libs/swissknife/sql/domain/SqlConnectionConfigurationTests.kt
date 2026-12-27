package sollecitom.libs.swissknife.sql.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.messageContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class SqlConnectionConfigurationTests {

    private val configuration = SqlConnectionConfiguration(root = "postgres")

    @Test
    fun `reading the client settings from an environment that sets none`() {

        val settings = configuration.clientSettings(Environment.EMPTY)

        assertThat(settings).isEqualTo(
            SqlClientSettings(
                connectionTimeout = SqlConnectionConfiguration.defaultConnectionTimeout,
                poolInitialSize = SqlConnectionConfiguration.defaultPoolInitialSize,
                poolMaximumSize = SqlConnectionConfiguration.defaultPoolMaximumSize,
                poolMaximumIdleTime = SqlConnectionConfiguration.defaultPoolMaximumIdleTime,
            )
        )
    }

    @Test
    fun `reading client settings the environment sets`() {

        val environment = Environment.from(
            configuration.connectionTimeout.environmentName to "5s",
            configuration.poolInitialSize.environmentName to "2",
            configuration.poolMaximumSize.environmentName to "4",
            configuration.poolMaximumIdleTime.environmentName to "10m",
        )

        val settings = configuration.clientSettings(environment)

        assertThat(settings).isEqualTo(SqlClientSettings(connectionTimeout = 5.seconds, poolInitialSize = 2, poolMaximumSize = 4, poolMaximumIdleTime = 10.minutes))
    }

    @Test
    fun `an initial pool size above the maximum is refused`() {

        val environment = Environment.from(configuration.poolInitialSize.environmentName to "5", configuration.poolMaximumSize.environmentName to "4")

        val reading = runCatching { configuration.clientSettings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres.pool.initial.size' must be at most 'postgres.pool.maximum.size'")
    }

    @Test
    fun `every problem is named at once`() {

        val environment = Environment.from(configuration.connectionTimeout.environmentName to "30", configuration.poolMaximumSize.environmentName to "0")

        val reading = runCatching { configuration.clientSettings(environment) }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("Invalid configuration value for 'postgres.connection.timeout'")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'postgres.pool.maximum.size' must be positive but was 0")
    }
}
