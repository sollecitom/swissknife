package sollecitom.libs.swissknife.sql.postgres.connection

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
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
import org.junit.jupiter.api.Assumptions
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
import sollecitom.libs.swissknife.test.utils.network.LoopbackRelay
import sollecitom.libs.swissknife.test.utils.network.SilentServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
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

            val attempt = catchingFailures { connect(query = "ssl=yes", defaultSslMode = PostgresSslMode.Prefer).close() }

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
    fun `connecting through a URL with libpq's other scheme`() {

        val options = postgres.connectionOptions().let { it.copy(schemeLessURI = URI(it.schemeLessURI.toString().replaceFirst("postgresql:", "postgres:"))) }

        val answer = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = PostgresSslMode.Disable, options = options).dataSource(NetworkTimeoutOnceOpen.None).connection.use { it.text("SELECT 1") }

        assertThat(answer).isEqualTo("1")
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
            catchingFailures { connection.execute("INSERT INTO accounts VALUES ('$ROW_VALUE')") }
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

            val attempt = catchingFailures { connect(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.None).use { it.execute("SELECT pg_sleep(${PostgresConnectionConfiguration.defaultResponseTimeout.inWholeSeconds + 2})") } }

            assertThat(attempt).isSuccess()
        }

        // A bounded timeout longer than the response timeout replaces it once the connection is open.
        @Test
        fun `running statements within and beyond a network timeout once open that's longer than the response timeout`() {

            val timeout = 4.seconds

            val within = catchingFailures { connect(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.Bounded.of(timeout)).use { it.execute("SELECT pg_sleep(3)") } }
            val beyond = catchingFailures { connect(networkTimeoutOnceOpen = NetworkTimeoutOnceOpen.Bounded.of(timeout)).use { it.execute("SELECT pg_sleep(6)") } }

            assertThat(within).isSuccess()
            assertThat(beyond).failedThrowing<PSQLException>()
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Opening {

        @Test
        fun `connecting past a silent host`() {

            SilentServer().use { silent ->
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(silent.address, postgres.address)).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { catchingFailures { dataSource.connection.use { } } }

                assertThat(attempt).isSuccess()
                assertThat(took).isBetween(PostgresConnectionConfiguration.defaultResponseTimeout, PostgresConnectionConfiguration.defaultResponseTimeout * 2)
            }
        }

        @Test
        fun `connecting past a silent host with a TLS mode that tries each host twice`() {

            SilentServer().use { silent ->
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(silent.address, postgres.address, query = "sslmode=prefer")).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { catchingFailures { dataSource.connection.use { } } }

                assertThat(attempt).isSuccess()
                assertThat(took).isBetween(PostgresConnectionConfiguration.defaultResponseTimeout * 2, PostgresConnectionConfiguration.defaultResponseTimeout * 3)
            }
        }

        // A pool sets the login timeout from how long one caller waits; an opening serves the pool, so it keeps its own bound.
        @Test
        fun `connecting to a server whose first answer comes later than the login timeout a pool sets`() {

            postgres.relay().use { relay ->
                relay.answering = LoopbackRelay.Pace.FirstBytesAfter(1500.milliseconds)
                // A response timeout well beyond the first answer's delay, so only the login timeout a pool sets could fail the opening.
                val settings = PostgresConnectionSettings(responseTimeout = 3.seconds)
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(relay.address), settings = settings).dataSource(NetworkTimeoutOnceOpen.None)
                dataSource.loginTimeout = 1

                val attempt = catchingFailures { dataSource.connection.use { } }

                assertThat(attempt).isSuccess()
            }
        }

        // A server whose accept queue is full never completes a TCP connect, so only the connection timeout ends the attempt, where the driver's own default would wait 10s.
        @Test
        fun `connecting to a server whose accept queue is full`() {

            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                val queued = fillAcceptQueueOf(server)
                try {
                    val settings = PostgresConnectionSettings(connectionTimeout = 1.seconds, responseTimeout = 1.seconds)
                    val address = "${server.inetAddress.hostAddress}:${server.localPort}"
                    val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(address), settings = settings).dataSource(NetworkTimeoutOnceOpen.None)

                    val (attempt, took) = measureTimedValue { catchingFailures { dataSource.connection.use { } } }

                    assertThat(attempt).failedThrowing<PSQLException>()
                    assertThat(took).isBetween(settings.connectionTimeout, settings.connectionTimeout + 2.seconds)
                } finally {
                    queued.forEach(Socket::close)
                }
            }
        }

        @Test
        fun `connecting to a server that trickles its answers`() = test(timeout = 30.seconds) {

            postgres.relay().use { relay ->
                relay.answering = LoopbackRelay.Pace.Trickling(interval = 200.milliseconds)
                val settings = PostgresConnectionSettings(connectionTimeout = 1.seconds, responseTimeout = 2.seconds, loginTimeout = 4.seconds)
                val dataSource = postgres.resolvedConnection(APPLICATION_NAME, defaultSslMode = ONE_TRY_PER_HOST, options = optionsWithHosts(relay.address), settings = settings).dataSource(NetworkTimeoutOnceOpen.None)

                val (attempt, took) = measureTimedValue { catchingFailures { dataSource.connection.use { } } }
                val attemptClosedItsConnection = suspendCatchingFailures { awaitUntil(within = 2.seconds) { relay.openConnections == 0 } }
                relay.answering = LoopbackRelay.Pace.AtOnce
                val afterwards = catchingFailures { dataSource.connection.use { } }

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

    // Connects to [server], which never accepts, until a connect hangs, so the next one does too. Skips the test where the system refuses connects to a full queue at once, or never stops completing them: only a hanging connect needs the connection timeout.
    private fun fillAcceptQueueOf(server: ServerSocket): List<Socket> {

        val queued = mutableListOf<Socket>()
        repeat(MAX_QUEUED_CONNECTIONS) {
            val socket = Socket()
            val failure = catchingFailures { socket.connect(InetSocketAddress(server.inetAddress, server.localPort), 200) }.exceptionOrNull()
            if (failure == null) {
                queued += socket
                return@repeat
            }
            socket.close()
            if (failure is SocketTimeoutException) return queued
            queued.forEach(Socket::close)
            Assumptions.abort<Nothing>("this system refuses connects to a full accept queue at once, so only a real network shows the connection timeout ending a connect that hangs")
        }
        queued.forEach(Socket::close)
        Assumptions.abort<Nothing>("this system completes every TCP connect to a server that never accepts, so a full accept queue can't be shown here")
    }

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
        // How many connects to a server that never accepts to try before deciding the system never stops completing them.
        const val MAX_QUEUED_CONNECTIONS = 512
        const val SNAKEOIL_CERTIFICATE = "/etc/ssl/certs/ssl-cert-snakeoil.pem"
        const val SNAKEOIL_KEY = "/etc/ssl/private/ssl-cert-snakeoil.key"
        // The name the driver gives the threads its own connect executor starts.
        const val DRIVER_CONNECT_THREAD = "PostgreSQL JDBC driver connection thread"
    }
}
