package sollecitom.libs.swissknife.sql.domain

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.SetTwice
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class SqlConnectionConfigurationTests {

    private val configuration = SqlConnectionConfiguration(root = "postgres")

    @Test
    fun `reading the client settings from an environment that sets only the connection options`() {

        val settings = configuration.clientSettings(environment())

        assertThat(settings.connectionOptions).isEqualTo(SqlConnectionOptions(schemeLessURI = URI(CONNECTION_URL), user = Name(USERNAME), password = Password(PASSWORD)))
        assertThat(settings.connectionTimeout).isEqualTo(SqlConnectionConfiguration.defaultConnectionTimeout)
        assertThat(settings.poolMaximumSize).isEqualTo(SqlClientSettings.PoolMaximumSize.DerivedByThePool)
        assertThat(settings.poolAcquireTimeout).isEqualTo(SqlConnectionConfiguration.defaultPoolAcquireTimeout)
    }

    @Test
    fun `reading client settings the environment sets`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "2s", configuration.poolMaximumSize.environmentName to "4", configuration.poolAcquireTimeout.environmentName to "3s")

        val settings = configuration.clientSettings(environment)

        assertThat(settings.connectionTimeout).isEqualTo(2.seconds)
        assertThat(settings.poolMaximumSize).isEqualTo(SqlClientSettings.PoolMaximumSize.Configured(size = 4))
        assertThat(settings.poolAcquireTimeout).isEqualTo(3.seconds)
    }

    @Test
    fun `reading client settings given as the connection URL's query options`() {

        val environment = environment(connectionUrl = "$CONNECTION_URL?sslmode=require&connectTimeout=PT2S&maxSize=4&maxAcquireTime=PT3S")

        val settings = configuration.clientSettings(environment)

        assertThat(settings.connectionTimeout).isEqualTo(2.seconds)
        assertThat(settings.poolMaximumSize).isEqualTo(SqlClientSettings.PoolMaximumSize.Configured(size = 4))
        assertThat(settings.poolAcquireTimeout).isEqualTo(3.seconds)
    }

    @Test
    fun `attempting to set client settings both by their keys and by the connection URL's query options`() {

        val environment = environment(
            configuration.connectionTimeout.environmentName to "2s",
            configuration.poolMaximumSize.environmentName to "4",
            connectionUrl = "$CONNECTION_URL?sslmode=require&connectTimeout=PT2S&maxSize=4&maxAcquireTime=soon",
        )

        val attempt = runCatching { configuration.clientSettings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            SetTwice(setting = "postgres.connection.timeout", otherName = "postgres.connection.url?connectTimeout"),
            SetTwice(setting = "postgres.pool.maximum.size", otherName = "postgres.connection.url?maxSize"),
            InvalidValue(setting = "postgres.connection.url?maxAcquireTime"),
        )
    }

    @Test
    fun `attempting to read client settings with several problems`() {

        val environment = Environment.from(configuration.connectionTimeout.environmentName to "30", configuration.poolMaximumSize.environmentName to "0", configuration.poolAcquireTimeout.environmentName to "500us")

        val attempt = runCatching { configuration.clientSettings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            MissingValue(setting = "postgres.connection.url"),
            MissingValue(setting = "postgres.authentication.username"),
            MissingValue(setting = "postgres.authentication.password"),
            InvalidValue(setting = "postgres.connection.timeout"),
            OutOfRange(setting = "postgres.pool.maximum.size", value = "0", accepts = "at least 1 and at most ${Int.MAX_VALUE}"),
            OutOfRange(setting = "postgres.pool.acquire.timeout", value = "500us", accepts = ACCEPTED_TIMEOUTS),
        )
    }

    @Test
    fun `reading the connection options beside keys under the root that name no setting`() {

        val environment = environment("POSTGRES_PORT" to "tcp://10.0.0.1:5432", "POSTGRES_SERVICE_HOST" to "10.0.0.1")

        val attempt = runCatching { configuration.options(environment) }

        assertThat(attempt).isSuccess()
    }

    @Test
    fun `attempting to read the connection options beside a key under a root that refuses unknown keys`() {

        val strict = SqlConnectionConfiguration(root = "postgres", unknownKeys = UnknownKeys.Refuse)
        val environment = environment("POSTGRES_USER" to "inherited")

        val attempt = runCatching { strict.options(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "postgres-user", root = "postgres"))
    }

    @Test
    fun `printing client settings`() {

        val printed = configuration.clientSettings(environment()).toString()

        assertThat(printed).contains(SqlConnectionConfiguration.defaultPoolAcquireTimeout.toString())
        assertThat(printed).doesNotContain(PASSWORD)
    }

    private fun environment(vararg entries: Pair<String, String>, connectionUrl: String = CONNECTION_URL) = Environment.from(
        configuration.url.environmentName to connectionUrl,
        configuration.username.environmentName to USERNAME,
        configuration.password.environmentName to PASSWORD,
        *entries,
    )

    private companion object {
        // Any connection options: reading the settings never connects.
        const val CONNECTION_URL = "postgresql://localhost:5432/database"
        const val USERNAME = "user"
        const val PASSWORD = "not-a-real-password"

        // The range every SQL client timeout accepts, as a refusal states it.
        const val ACCEPTED_TIMEOUTS = "at least 1ms and at most 24d 20h 31m 23.647s"
    }
}
