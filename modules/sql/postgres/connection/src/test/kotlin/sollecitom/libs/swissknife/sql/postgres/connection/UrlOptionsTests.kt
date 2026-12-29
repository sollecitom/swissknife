package sollecitom.libs.swissknife.sql.postgres.connection

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import assertk.Assert
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSuccess
import assertk.assertions.prop
import assertk.assertions.single
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.NotAccepted
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URI
import java.net.URLEncoder
import kotlin.text.Charsets.UTF_8

@TestInstance(PER_CLASS)
class UrlOptionsTests {

    private val refused = RefusedUrlOptions(ConnectionSettingNames.documented())

    @Test
    fun `attempting to connect with each refused option, and the host, port and database however spelt`() {

        val names = refused.refusedNames + listOf("host", "Port", "DBNAME")

        val unrefused = names.filterNot { name -> catchingFailures { resolve(query = "$name=x") }.isRefusing(option = name) }

        assertThat(unrefused).isEmpty()
    }

    @Test
    fun `attempting to connect with the URL form of a timeout`() {

        val attempt = catchingFailures { resolve(query = "connectTimeout=PT5S") }

        assertThat(attempt).refusedOnly(option = "connectTimeout").prop(NotAccepted::reason).contains("<root>.connection.timeout")
    }

    // Whoever uses the connection refuses what its own use overrides, naming its own settings.
    @Test
    fun `naming only the settings every user of a connection reads in each refusal`() {

        val names = ConnectionSettingNames.documented()
        val everyUsersSettings = setOf(names.url, names.username, names.password, names.connectionTimeout, names.responseTimeout, names.loginTimeout)
        val reasons = refused.refusedNames.mapNotNull(refused::reasonFor)

        val namingOtherSettings = reasons.filter { reason -> Regex("'(<root>\\.[^']+)'").findAll(reason).any { it.groupValues[1] !in everyUsersSettings } }

        assertThat(namingOtherSettings).isEmpty()
    }

    // The driver reads these as they are, checking them as it connects, and ignores the names it doesn't know.
    @Test
    fun `connecting with options the driver reads as they are, and names it ignores`() {

        val query = listOf(
            "prepareThreshold=0",
            "preferQueryMode=simple",
            "gssEncMode=disable",
            "sslResponseTimeout=5000",
            "requireAuth=scram-sha-256,md5",
            "readOnly=true",
            "logServerErrorDetail=false",
            "sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",
            "options=${"-c statement_timeout=0 -c search_path=orders".urlEncoded()}",
            "sslMode=require",
            "frobnicate=true",
        ).joinToString(separator = "&")

        val attempt = catchingFailures { resolve(query) }

        assertThat(attempt).isSuccess()
    }

    // The driver reads options from the first `?` to the end of the URL, a fragment included.
    @ParameterizedTest
    @ValueSource(strings = ["$URL_WITHOUT_QUERY?ApplicationName=x#&host=elsewhere", "$URL_WITHOUT_QUERY#?host=elsewhere"])
    fun `attempting to connect with a refused option after a '#'`(url: String) {

        val attempt = catchingFailures { ResolvedPostgresConnection.of(options(url = url), applicationName = APPLICATION_NAME, defaultSslMode = DEFAULT_SSL_MODE) }

        assertThat(attempt).refusedOnly(option = "host")
    }

    @Test
    fun `resolving a URL with libpq's other scheme, and attempting one with a scheme Postgres doesn't read`() {

        val postgres = catchingFailures { ResolvedPostgresConnection.of(options(url = "postgres://localhost:5432/database"), applicationName = APPLICATION_NAME, defaultSslMode = DEFAULT_SSL_MODE) }
        val other = catchingFailures { ResolvedPostgresConnection.of(options(url = "mysql://localhost:5432/database"), applicationName = APPLICATION_NAME, defaultSslMode = DEFAULT_SSL_MODE) }

        assertThat(postgres).isSuccess()
        assertThat(other).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>().prop(NotAccepted::reason).contains("postgresql://")
    }

    @Test
    fun `attempting to connect with credentials in the URL's user information`() {

        val attempt = catchingFailures { ResolvedPostgresConnection.of(options(url = "postgresql://user:$URL_PASSWORD@localhost:5432/database"), applicationName = APPLICATION_NAME, defaultSslMode = DEFAULT_SSL_MODE) }

        val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>()
        refusal.prop(NotAccepted::setting).isEqualTo("<root>.connection.url")
        refusal.prop(NotAccepted::reason).contains("<root>.authentication.password")
        refusal.transform { it.toString() }.doesNotContain(URL_PASSWORD)
    }

    private fun resolve(query: String) = ResolvedPostgresConnection.of(options(url = "$URL_WITHOUT_QUERY?$query"), applicationName = APPLICATION_NAME, defaultSslMode = DEFAULT_SSL_MODE)

    private fun options(url: String) = SqlConnectionOptions(schemeLessURI = URI.create(url), user = Name("user"), password = Password("not-a-real-password"))

    private fun option(name: String) = "<root>.connection.url?$name"

    private fun String.urlEncoded() = URLEncoder.encode(this, UTF_8)

    private fun Result<*>.isRefusing(option: String) = (exceptionOrNull() as? ConfigurationRefused)?.problems.orEmpty().any { it is NotAccepted && it.setting == option(option) }

    private fun Assert<Result<*>>.refusedOnly(option: String): Assert<NotAccepted> = failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>().also { it.prop(NotAccepted::setting).isEqualTo(option(option)) }

    private companion object {
        // Any database: resolving a connection never connects.
        const val URL_WITHOUT_QUERY = "postgresql://localhost:5432/database"
        const val URL_PASSWORD = "password-in-the-url"
        val APPLICATION_NAME = Name("url-options-tests")
        val DEFAULT_SSL_MODE = PostgresSslMode.Disable
    }
}
