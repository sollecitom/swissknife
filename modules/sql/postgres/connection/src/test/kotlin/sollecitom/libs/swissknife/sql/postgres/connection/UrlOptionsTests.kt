package sollecitom.libs.swissknife.sql.postgres.connection

import assertk.Assert
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.doesNotContain
import assertk.assertions.extracting
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSuccess
import assertk.assertions.prop
import assertk.assertions.single
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.PGProperty
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.NotAccepted
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.File
import java.net.URI
import java.net.URLEncoder
import kotlin.text.Charsets.UTF_8

@TestInstance(PER_CLASS)
class UrlOptionsTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class Classification {

        private val classification = UrlOptionClassification(ConnectionSettingNames.documented())
        private val driverOptions = PGProperty.entries.map(PGProperty::getName)

        @Test
        fun `classifying every option the driver reads`() {

            val unclassified = driverOptions.filter { classification.verdictOn(it) is UrlOptionVerdict.Unknown }

            assertThat(unclassified).isEmpty()
        }

        @Test
        fun `classifying each of the driver's options once`() {

            val classifiedTwice = classification.acceptedOptions.keys.intersect(classification.refusedOptions.keys)
            val classifiedButNotTheDriver = (classification.acceptedOptions.keys + classification.refusedOptions.keys) - driverOptions.toSet()

            assertThat(classifiedTwice).isEmpty()
            assertThat(classifiedButNotTheDriver).isEmpty()
        }

        @Test
        fun `classifying R2DBC's names apart from the driver's`() {

            val sharedWithTheDriver = classification.r2dbcNames.keys.intersect(driverOptions.toSet())

            assertThat(sharedWithTheDriver).isEmpty()
        }

        @Test
        fun `attempting to connect with each refused name`() {

            val refusedNames = classification.refusedOptions.keys + classification.r2dbcNames.keys

            val unrefused = refusedNames.filterNot { name -> runCatching { resolve(query = "$name=x") }.isRefusing(option = name) }

            assertThat(unrefused).isEmpty()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Refusals {

        @Test
        fun `attempting to connect with the URL form of a setting`() {

            val attempt = runCatching { resolve(query = "connectTimeout=PT5S") }

            assertThat(attempt).refusedOnly(option = "connectTimeout").prop(NotAccepted::reason).contains("<root>.connection.timeout")
        }

        @ParameterizedTest
        @ValueSource(strings = ["maxSize=4", "maxAcquireTime=PT3S", "initialSize=2", "statementTimeout=5s", "fetchSize=100"])
        fun `attempting to connect with R2DBC's name for a client setting`(option: String) {

            val attempt = runCatching { resolve(query = option) }

            assertThat(attempt).refusedOnly(option = option.substringBefore('=')).prop(NotAccepted::reason).contains("<root>.")
        }

        @Test
        fun `attempting to connect with R2DBC's spelling of a driver option`() {

            val attempt = runCatching { resolve(query = "sslMode=require") }

            assertThat(attempt).refusedOnly(option = "sslMode").prop(NotAccepted::reason).contains("'sslmode'")
        }

        @Test
        fun `attempting to connect with R2DBC's lock wait timeout`() {

            val attempt = runCatching { resolve(query = "lockWaitTimeout=PT5S") }

            assertThat(attempt).refusedOnly(option = "lockWaitTimeout").prop(NotAccepted::reason).contains("lock_timeout")
        }

        @ParameterizedTest
        @ValueSource(strings = ["readOnly=true", "readOnlyMode=always"])
        fun `attempting to connect with a read-only option the pool overrides`(option: String) {

            val attempt = runCatching { resolve(query = option) }

            assertThat(attempt).refusedOnly(option = option.substringBefore('=')).prop(NotAccepted::reason).contains("read-only access")
        }

        @ParameterizedTest
        @ValueSource(strings = ["PGHOST=elsewhere", "host=elsewhere", "Port=6543", "dbname=other", "service=other"])
        fun `attempting to connect with an option that points the connection elsewhere`(option: String) {

            val attempt = runCatching { resolve(query = option) }

            assertThat(attempt).refusedOnly(option = option.substringBefore('=')).prop(NotAccepted::reason).contains("somewhere other")
        }

        @Test
        fun `attempting to connect with credentials in the URL's query`() {

            val attempt = runCatching { resolve(query = "password=secret") }

            assertThat(attempt).refusedOnly(option = "password").prop(NotAccepted::reason).contains("<root>.authentication.password")
        }

        @Test
        fun `attempting to connect with names no option has`() {

            val attempt = runCatching { resolve(query = "sslmod=require&frobnicate=true") }

            val problems = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems)
            problems.extracting { (it as NotAccepted).setting }.containsOnly(option("sslmod"), option("frobnicate"))
            problems.transform { it.filterIsInstance<NotAccepted>().single { it.setting == option("sslmod") }.reason }.contains("'sslmode'")
            problems.transform { it.filterIsInstance<NotAccepted>().single { it.setting == option("frobnicate") }.reason }.doesNotContain("did you mean")
        }

        @Test
        fun `attempting to connect with an option given twice`() {

            val attempt = runCatching { resolve(query = "sslmode=require&sslmode=disable") }

            assertThat(attempt).refusedOnly(option = "sslmode").prop(NotAccepted::reason).contains("more than once")
        }

        @Test
        fun `attempting to connect with credentials in the URL's user information`() {

            val attempt = runCatching { ResolvedPostgresConnection.of(options(url = "postgresql://user:$URL_PASSWORD@localhost:5432/database"), applicationName = APPLICATION_NAME) }

            val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>()
            refusal.prop(NotAccepted::setting).isEqualTo("<root>.connection.url")
            refusal.prop(NotAccepted::reason).contains("<root>.authentication.password")
            refusal.transform { it.toString() }.doesNotContain(URL_PASSWORD)
        }

        @Test
        fun `attempting to connect with a URL whose fragment the driver would read as part of an option`() {

            val attempt = runCatching { ResolvedPostgresConnection.of(options(url = "$URL_WITHOUT_QUERY?sslmode=require#fragment"), applicationName = APPLICATION_NAME) }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "<root>.connection.url"))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Values {

        @TempDir
        lateinit var folder: File

        @Test
        fun `connecting with every accepted option set to a value it takes`() {

            val file = folder.resolve("readable.pem").apply { writeText("not a real certificate") }
            val query = listOf(
                "sslmode=require",
                "ssl=true",
                "sslNegotiation=postgres",
                "ApplicationName=orders",
                "sslrootcert=${file.path}",
                "sslcert=${file.path}",
                "sslkey=${file.path}",
                "sslpassword=secret",
                "channelBinding=prefer",
                "currentSchema=orders",
                "options=${"-c lock_timeout=5s -c default_transaction_isolation=serializable".urlEncoded()}",
                "targetServerType=primary",
                "loadBalanceHosts=false",
                "hostRecheckSeconds=10",
                "tcpKeepAlive=true",
                "tcpNoDelay=true",
                "preparedStatementCacheQueries=0",
                "preparedStatementCacheSizeMiB=5",
            ).joinToString(separator = "&")

            val attempt = runCatching { resolve(query) }

            assertThat(attempt).isSuccess()
        }

        @ParameterizedTest
        @ValueSource(strings = ["ssl=", "ssl", "ssl=yes", "sslmode=required", "sslNegotiation=tls", "channelBinding=always", "targetServerType=any-server", "tcpKeepAlive=1", "hostRecheckSeconds=x", "preparedStatementCacheQueries=-1", "currentSchema=", "sslpassword=", "ApplicationName=%20", "sslrootcert=/no/such/file.pem"])
        fun `attempting to connect with an accepted option set to a value it doesn't take`(option: String) {

            val attempt = runCatching { resolve(query = option) }

            assertThat(attempt).refusedOnly(option = option.substringBefore('='))
        }

        @Test
        fun `attempting to connect with an application name Postgres would cut short`() {

            val attempt = runCatching { resolve(query = "ApplicationName=${"é".repeat(32)}") }

            assertThat(attempt).refusedOnly(option = "ApplicationName").prop(NotAccepted::reason).contains("63 bytes")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ServerSettings {

        @ParameterizedTest
        @ValueSource(strings = ["-c TimeZone=UTC", "-c application_name=orders", "-c DateStyle=German", "-c client_encoding=LATIN1", "--search-path=orders", "-c statement_timeout=1s", "-cidle_in_transaction_session_timeout=1s", "-c transaction_isolation=serializable", "-c transaction_read_only=on", "-c transaction_deferrable=on", "-c extra_float_digits=0"])
        fun `attempting to connect with a server setting that's overridden or does nothing at start-up`(settings: String) {

            val attempt = runCatching { resolve(query = "options=${settings.urlEncoded()}") }

            assertThat(attempt).refusedOnly(option = "options")
        }

        @Test
        fun `attempting to connect with server settings naming what replaces each`() {

            val settings = "-c search_path=orders -c statement_timeout=1s -c transaction_isolation=serializable"

            val attempt = runCatching { resolve(query = "options=${settings.urlEncoded()}") }

            val reasons = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).transform { problems -> problems.map { (it as NotAccepted).reason } }
            reasons.transform { it.single { reason -> "search_path" in reason } }.contains("currentSchema")
            reasons.transform { it.single { reason -> "statement_timeout" in reason } }.contains("<root>.statement.timeout")
            reasons.transform { it.single { reason -> "transaction_isolation" in reason } }.contains("default_transaction_isolation")
        }

        @Test
        fun `attempting to connect with server settings in R2DBC's form`() {

            val attempt = runCatching { resolve(query = "options=${"lock_timeout=5s;default_transaction_read_only=on".urlEncoded()}") }

            assertThat(attempt).refusedOnly(option = "options").prop(NotAccepted::reason).contains("-c lock_timeout=5s -c default_transaction_read_only=on")
        }

        @Test
        fun `attempting to connect with server settings that aren't name and value pairs`() {

            val attempt = runCatching { resolve(query = "options=${"-c lock_timeout".urlEncoded()}") }

            assertThat(attempt).refusedOnly(option = "options")
        }
    }

    private fun resolve(query: String) = ResolvedPostgresConnection.of(options(url = "$URL_WITHOUT_QUERY?$query"), applicationName = APPLICATION_NAME)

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
    }
}
