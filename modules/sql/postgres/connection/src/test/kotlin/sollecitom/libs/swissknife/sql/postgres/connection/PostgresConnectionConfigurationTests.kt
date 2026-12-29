package sollecitom.libs.swissknife.sql.postgres.connection

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSuccess
import assertk.assertions.prop
import assertk.assertions.single
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PostgresConnectionConfigurationTests {

    private val configuration = PostgresConnectionConfiguration(root = "postgres")

    @Test
    fun `resolving a connection from an environment that sets only where and as whom it connects`() {

        val connection = configuration.resolve(environment(), APPLICATION_NAME, DEFAULT_SSL_MODE)

        assertThat(connection.settings.connectionTimeout).isEqualTo(PostgresConnectionConfiguration.defaultConnectionTimeout)
        assertThat(connection.settings.responseTimeout).isEqualTo(PostgresConnectionConfiguration.defaultResponseTimeout)
        assertThat(connection.settings.loginTimeout).isEqualTo(PostgresConnectionConfiguration.defaultLoginTimeout)
    }

    @Test
    fun `resolving a connection whose timeouts the environment sets`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "3s", configuration.responseTimeout.environmentName to "1s", configuration.loginTimeout.environmentName to "4500ms")

        val connection = configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE)

        assertThat(connection.settings.connectionTimeout).isEqualTo(3.seconds)
        assertThat(connection.settings.responseTimeout).isEqualTo(1.seconds)
        assertThat(connection.settings.loginTimeout).isEqualTo(4.5.seconds)
    }

    @Test
    fun `attempting to resolve a connection with timeouts the driver can't take`() {

        val environment = environment(configuration.connectionTimeout.environmentName to "1500ms", configuration.responseTimeout.environmentName to "0s", configuration.loginTimeout.environmentName to "1500us")

        val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            OutOfRange(setting = "postgres.connection.timeout", value = "1.5s", accepts = WHOLE_SECONDS),
            OutOfRange(setting = "postgres.connection.response.timeout", value = "0s", accepts = WHOLE_SECONDS),
            OutOfRange(setting = "postgres.connection.login.timeout", value = "1.5ms", accepts = WHOLE_MILLISECONDS),
        )
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class TimeoutsAgainstEachOther {

        @Test
        fun `attempting to resolve a connection to three hosts whose silent hosts would spend the whole connection timeout`() {

            val environment = environment(configuration.responseTimeout.environmentName to "3s", connectionUrl = "postgresql://one:5432,two:5432,three:5432/database")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<OutOfRange>()
            refusal.prop(OutOfRange::setting).isEqualTo("postgres.connection.timeout")
            refusal.prop(OutOfRange::accepts).contains("6s")
            refusal.prop(OutOfRange::accepts).contains("postgres.connection.response.timeout")
        }

        @Test
        fun `attempting to resolve a connection to two hosts with a TLS mode that tries each host twice`() {

            val environment = environment(configuration.responseTimeout.environmentName to "3s", configuration.loginTimeout.environmentName to "30s", connectionUrl = "postgresql://one:5432,two:5432/database?sslmode=prefer")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<OutOfRange>()
            refusal.prop(OutOfRange::setting).isEqualTo("postgres.connection.timeout")
            refusal.prop(OutOfRange::accepts).contains("TLS mode prefer")
        }

        @Test
        fun `attempting to resolve a connection to two hosts with no TLS mode in the URL, preferring TLS by default`() {

            val environment = environment(configuration.responseTimeout.environmentName to "3s", configuration.loginTimeout.environmentName to "30s", connectionUrl = "postgresql://one:5432,two:5432/database")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, defaultSslMode = PostgresSslMode.Prefer) }

            val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<OutOfRange>()
            refusal.prop(OutOfRange::setting).isEqualTo("postgres.connection.timeout")
            refusal.prop(OutOfRange::accepts).contains("TLS mode prefer")
        }

        @Test
        fun `attempting to resolve a connection to two hosts with a TLS mode that tries each host once`() {

            val environment = environment(configuration.responseTimeout.environmentName to "3s", connectionUrl = "postgresql://one:5432,two:5432/database?sslmode=require")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            assertThat(attempt).isSuccess()
        }

        @Test
        fun `attempting to resolve a connection whose login timeout ends before the last host's handshake could start`() {

            val environment = environment(configuration.loginTimeout.environmentName to "7s")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<OutOfRange>()
            refusal.prop(OutOfRange::setting).isEqualTo("postgres.connection.login.timeout")
            refusal.prop(OutOfRange::accepts).contains("7s")
        }

        @Test
        fun `attempting to resolve a connection whose login timeout outlasts the worst case before the last host's handshake`() {

            val environment = environment(configuration.loginTimeout.environmentName to "7001ms")

            val attempt = catchingFailures { configuration.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            assertThat(attempt).isSuccess()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class UnknownKeysUnderTheRoot {

        private val strict = PostgresConnectionConfiguration(root = "postgres", unknownKeys = UnknownKeys.Refuse)

        @Test
        fun `attempting to resolve a connection under a root that refuses unknown keys, beside every key declared and a misspelt one`() {

            val environment = environment(strict.connectionTimeout.environmentName to "5s", strict.responseTimeout.environmentName to "2s", strict.loginTimeout.environmentName to "15s", "POSTGRES_CONNECTION_TIMOUT" to "5s")

            val attempt = catchingFailures { strict.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE) }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "postgres-connection-timout", root = "postgres"))
        }

        @Test
        fun `resolving a connection for a configuration composing this one, beside a key only the composer declares`() {

            val problems = ConfigurationProblems()
            val environment = environment("POSTGRES_POOL_INITIAL_SIZE" to "4")

            val connection = strict.resolve(environment, APPLICATION_NAME, DEFAULT_SSL_MODE, problems)
            val outcome = catchingFailures { problems.reportAndRefuseIfAny() }

            assertThat(connection).isNotNull()
            assertThat(outcome).isSuccess()
        }

        @Test
        fun `naming every key declared, here and where the connection is made`() {

            val names = strict.keys.map { it.name }

            assertThat(names.groupBy { it }.filterValues { it.size > 1 }.keys).isEmpty()
        }
    }

    @Test
    fun `printing a resolved connection`() {

        val connection = configuration.resolve(environment(connectionUrl = "$CONNECTION_URL?sslpassword=$PASSWORD"), APPLICATION_NAME, DEFAULT_SSL_MODE)

        val printed = connection.toString()

        assertThat(printed).contains(CONNECTION_URL)
        assertThat(printed).contains(PostgresConnectionConfiguration.defaultLoginTimeout.toString())
        assertThat(printed).doesNotContain(PASSWORD)
    }

    private fun environment(vararg entries: Pair<String, String>, connectionUrl: String = CONNECTION_URL) = Environment.from(
        configuration.connection.url.environmentName to connectionUrl,
        configuration.connection.username.environmentName to USERNAME,
        configuration.connection.password.environmentName to PASSWORD,
        *entries,
    )

    private companion object {
        // Any connection options: resolving a connection never connects.
        const val CONNECTION_URL = "postgresql://localhost:5432/database"
        const val USERNAME = "user"
        const val PASSWORD = "not-a-real-password"
        val APPLICATION_NAME = Name("connection-tests")

        // The ranges the timeouts accept, as a refusal states them.
        const val WHOLE_SECONDS = "a whole number of seconds, at least 1s and at most 2147483647s, the most the driver takes"
        // Each user of a connection decides its default TLS mode; one that tries each host once keeps the timeout arithmetic here simple.
        val DEFAULT_SSL_MODE = PostgresSslMode.Disable
        const val WHOLE_MILLISECONDS = "a whole number of milliseconds, at least 1ms and at most 24d 20h 31m 23.647s"
    }
}
