package sollecitom.libs.swissknife.sql.postgres.connection

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.postgresql.util.PSQLException
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection.NetworkTimeoutOnceOpen
import sollecitom.libs.swissknife.sql.postgres.container.PORT
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.net.InetSocketAddress
import java.net.URI
import java.sql.Connection
import java.sql.DriverManager
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class ResolvedPostgresConnectionTests {

    // A server offering TLS, with the certificate the image ships, so a client that would try TLS on its own uses it.
    private val postgres = newPostgresContainer().withServerSettings("ssl" to "on", "ssl_cert_file" to SNAKEOIL_CERTIFICATE, "ssl_key_file" to SNAKEOIL_KEY).apply { start() }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Tls {

        @Test
        fun `connecting with no TLS option to a server that offers TLS, preferring TLS by default`() {

            val usesTls = connect(defaultSslMode = PostgresSslMode.Prefer).use { it.usesTls() }

            assertThat(usesTls).isTrue()
        }

        @Test
        fun `connecting with no TLS option to a server that offers TLS, without TLS by default`() {

            val usesTls = connect(defaultSslMode = PostgresSslMode.Disable).use { it.usesTls() }

            assertThat(usesTls).isFalse()
        }

        // As the driver reads it, ssl=false asks for no TLS mode, so the default applies.
        @Test
        fun `connecting with ssl=false, preferring TLS by default`() {

            val usesTls = connect(query = "ssl=false", defaultSslMode = PostgresSslMode.Prefer).use { it.usesTls() }

            assertThat(usesTls).isTrue()
        }

        // The driver refuses to connect with an ssl it can't read, rather than fall back to a default.
        @Test
        fun `connecting with an ssl the driver can't read, preferring TLS by default`() {

            val attempt = runCatching { connect(query = "ssl=yes", defaultSslMode = PostgresSslMode.Prefer).close() }

            assertThat(attempt).failedThrowing<PSQLException>().messageContains("ssl")
        }

        @Test
        fun `connecting with ssl=false, without TLS by default`() {

            val usesTls = connect(query = "ssl=false", defaultSslMode = PostgresSslMode.Disable).use { it.usesTls() }

            assertThat(usesTls).isFalse()
        }

        @Test
        fun `connecting with TLS required`() {

            val usesTls = connect(query = "ssl=true&sslmode=require", defaultSslMode = PostgresSslMode.Disable).use { it.usesTls() }

            assertThat(usesTls).isTrue()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Naming {

        @Test
        fun `connecting with no application name in the URL`() {

            val name = connect().use { it.text("SHOW application_name") }

            assertThat(name).isEqualTo(APPLICATION_NAME.value)
        }

        @Test
        fun `connecting with the URL's application name`() {

            val name = connect(query = "ApplicationName=named-in-the-url").use { it.text("SHOW application_name") }

            assertThat(name).isEqualTo("named-in-the-url")
        }
    }

    @Test
    fun `connecting with a current schema`() {

        val searchPath = connect(query = "currentSchema=orders").use { it.text("SHOW search_path") }

        assertThat(searchPath).isEqualTo("orders")
    }

    // Resolving a connection leaves the driver's default for the server's detail line: whoever uses the connection decides whether its messages carry it.
    @Test
    fun `breaking a unique constraint`() {

        val attempt = connect().use { connection ->
            connection.execute("CREATE TEMPORARY TABLE accounts (holder TEXT PRIMARY KEY)")
            connection.execute("INSERT INTO accounts VALUES ('$ROW_VALUE')")
            runCatching { connection.execute("INSERT INTO accounts VALUES ('$ROW_VALUE')") }
        }

        val failure = assertThat(attempt).failedThrowing<PSQLException>()
        failure.messageContains("duplicate key")
        failure.transform { it.message.orEmpty() }.contains(ROW_VALUE)
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class OnceOpen {

        @Test
        fun `running a statement that outlasts the response timeout, with no network timeout once open`() {

            val attempt = runCatching { connect(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.None).use { it.execute("SELECT pg_sleep(${PostgresConnectionConfiguration.defaultResponseTimeout.inWholeSeconds + 2})") } }

            assertThat(attempt).isSuccess()
        }

        @Test
        fun `running a statement that outlasts the network timeout once open`() {

            val timeout = 1.seconds

            val attempt = runCatching { connect(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.Bounded.of(timeout)).use { it.execute("SELECT pg_sleep(${timeout.inWholeSeconds + 2})") } }

            assertThat(attempt).failedThrowing<PSQLException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Opening {

        @Test
        fun `connecting past a silent host`() {

            SilentServer().use { silent ->
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(silent.address, postgres.address)).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { runCatching { dataSource.connection.use { } } }

                assertThat(attempt).isSuccess()
                assertThat(took).isBetween(PostgresConnectionConfiguration.defaultResponseTimeout, PostgresConnectionConfiguration.defaultResponseTimeout * 2)
            }
        }

        @Test
        fun `connecting past a silent host with a TLS mode that tries each host twice`() {

            SilentServer().use { silent ->
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(silent.address, postgres.address, query = "sslmode=prefer")).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { runCatching { dataSource.connection.use { } } }

                assertThat(attempt).isSuccess()
                assertThat(took).isBetween(PostgresConnectionConfiguration.defaultResponseTimeout * 2, PostgresConnectionConfiguration.defaultResponseTimeout * 3)
            }
        }

        // A pool sets the login timeout from how long one caller waits; an opening serves the pool, so it keeps its own bound.
        @Test
        fun `connecting to a server whose first answer comes later than the login timeout a pool sets`() {

            postgres.relay().use { relay ->
                relay.answering = LoopbackRelay.Answering.FirstBytesAfter(1500.milliseconds)
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(relay.address)).dataSource(NetworkTimeoutOnceOpen.None)
                dataSource.loginTimeout = 1

                val attempt = runCatching { dataSource.connection.use { } }

                assertThat(attempt).isSuccess()
            }
        }

        @Test
        fun `connecting to a server that trickles its answers`() = test(timeout = 30.seconds) {

            postgres.relay().use { relay ->
                relay.answering = LoopbackRelay.Answering.Trickling(interval = 200.milliseconds)
                val settings = PostgresConnectionSettings(connectionTimeout = 1.seconds, responseTimeout = 2.seconds, loginTimeout = 4.seconds)
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(relay.address), settings = settings).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { runCatching { dataSource.connection.use { } } }
                val attemptClosedItsConnection = runCatching { awaitUntil(within = 2.seconds) { relay.openConnections == 0 } }
                relay.answering = LoopbackRelay.Answering.AtOnce
                val afterwards = runCatching { dataSource.connection.use { } }

                assertThat(attempt).failedThrowing<PSQLException>()
                assertThat(took).isBetween(settings.loginTimeout, settings.loginTimeout + 2.seconds)
                assertThat(attemptClosedItsConnection).isSuccess()
                assertThat(platformConnectThreads()).isEmpty()
                assertThat(DriverManager.getLoginTimeout()).isEqualTo(0)
                assertThat(afterwards).isSuccess()
            }
        }
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()

    private fun connect(query: String? = null, networkTimeoutOnceOpen: NetworkTimeoutOnceOpen = NetworkTimeoutOnceOpen.None, defaultSslMode: PostgresSslMode = PostgresSslMode.Prefer): Connection = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = defaultSslMode, options = optionsWithHosts(postgres.address, query = query)).dataSource(networkTimeoutOnceOpen).connection

    private fun optionsWithHosts(vararg addresses: String, query: String? = null): SqlConnectionOptions = postgres.connectionOptions().let { options ->
        options.copy(schemeLessURI = URI.create("postgresql://${addresses.joinToString(separator = ",")}${options.schemeLessURI.rawPath}${query?.let { "?$it" }.orEmpty()}"))
    }

    private val PostgresDockerContainer.address get() = "$host:${getMappedPort(PostgresDockerContainer.PORT)}"

    private fun PostgresDockerContainer.relay() = LoopbackRelay(InetSocketAddress(host, getMappedPort(PostgresDockerContainer.PORT)))

    private fun Connection.usesTls() = text("SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()") == "t"

    private fun Connection.text(query: String): String? = createStatement().use { statement -> statement.executeQuery(query).use { it.next(); it.getString(1) } }

    private fun Connection.execute(statement: String) = createStatement().use { it.execute(statement) }

    // The threads the driver's own connect executor starts, each kept by an attempt it gave up on until the server finishes answering.
    private fun platformConnectThreads() = Thread.getAllStackTraces().keys.filter { it.name == DRIVER_CONNECT_THREAD }

    private suspend fun awaitUntil(within: Duration, condition: () -> Boolean) = withTimeout(within) {
        while (!condition()) {
            delay(50.milliseconds)
        }
    }

    private companion object {
        val APPLICATION_NAME = Name("resolved-connection-tests")
        // A value a row holds, which only the server's detail line names.
        const val ROW_VALUE = "holder-named-only-in-the-detail"
        // The certificate and key the Postgres image ships for TLS.
        // A default TLS mode that tries each host once, so the opening tests' timings count one response timeout per silent host.
        val ONE_TRY_PER_HOST = PostgresSslMode.Disable
        const val SNAKEOIL_CERTIFICATE = "/etc/ssl/certs/ssl-cert-snakeoil.pem"
        const val SNAKEOIL_KEY = "/etc/ssl/private/ssl-cert-snakeoil.key"
        // The name the driver gives the threads its own connect executor starts.
        const val DRIVER_CONNECT_THREAD = "PostgreSQL JDBC driver connection thread"
    }
}
