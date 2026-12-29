package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI

@TestInstance(PER_CLASS)
class SqlConnectionConfigurationTests {

    private val configuration = SqlConnectionConfiguration(root = "postgres")

    @Test
    fun `reading the connection options from an environment`() {

        val options = configuration.options(environment())

        assertThat(options).isEqualTo(SqlConnectionOptions(schemeLessURI = URI(CONNECTION_URL), user = Name(USERNAME), password = Password(PASSWORD)))
    }

    @Test
    fun `attempting to read the connection options with several problems`() {

        val environment = Environment.from(configuration.url.environmentName to "not a URI")

        val attempt = catchingFailures { configuration.options(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            InvalidValue(setting = "postgres.connection.url"),
            MissingValue(setting = "postgres.authentication.username"),
            MissingValue(setting = "postgres.authentication.password"),
        )
    }

    @Test
    fun `reading the connection options beside keys under the root that name no setting`() {

        val environment = environment("POSTGRES_PORT" to "tcp://10.0.0.1:5432", "POSTGRES_SERVICE_HOST" to "10.0.0.1")

        val attempt = catchingFailures { configuration.options(environment) }

        assertThat(attempt).isSuccess()
    }

    @Test
    fun `attempting to read the connection options beside a key under a root that refuses unknown keys`() {

        val strict = SqlConnectionConfiguration(root = "postgres", unknownKeys = UnknownKeys.Refuse)
        val environment = environment("POSTGRES_USER" to "inherited")

        val attempt = catchingFailures { strict.options(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "postgres-user", root = "postgres"))
    }

    private fun environment(vararg entries: Pair<String, String>) = Environment.from(
        configuration.url.environmentName to CONNECTION_URL,
        configuration.username.environmentName to USERNAME,
        configuration.password.environmentName to PASSWORD,
        *entries,
    )

    private companion object {
        // Any connection options: reading them never connects.
        const val CONNECTION_URL = "postgresql://localhost:5432/database"
        const val USERNAME = "user"
        const val PASSWORD = "not-a-real-password"
    }
}
