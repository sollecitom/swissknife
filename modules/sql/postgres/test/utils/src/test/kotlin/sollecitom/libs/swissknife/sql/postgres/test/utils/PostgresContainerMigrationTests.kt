package sollecitom.libs.swissknife.sql.postgres.test.utils

import assertk.assertThat
import assertk.assertions.isSuccess
import assertk.assertions.isTrue
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.sql.DriverManager
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures

@TestInstance(PER_CLASS)
class PostgresContainerMigrationTests {

    private val postgres = newPostgresContainer()
    private val offeringTls = newPostgresContainer().withServerSettings("ssl" to "on", "ssl_cert_file" to SNAKEOIL_CERTIFICATE, "ssl_key_file" to SNAKEOIL_KEY)

    @Test
    fun `starting a container and applying a migration that outlasts the response timeout`() = test {

        val attempt = suspendCatchingFailures { postgres.startAndApplyMigrations(locations = setOf("classpath:database/slow-migrations")) }

        assertThat(attempt).isSuccess()
    }

    // A migrator handing its URL to the driver used TLS whenever the server offered it and the URL asked for no TLS mode, as the driver's default does.
    @Test
    fun `starting a container that offers TLS and applying migrations, with no TLS option in the URL`() = test {

        offeringTls.startAndApplyMigrations(locations = setOf("classpath:database/tls-recording-migrations"))

        val options = offeringTls.connectionOptions()
        val migratedOverTls = DriverManager.getConnection(options.jdbcURI.toString(), options.user.value, options.password.value).use { connection -> connection.createStatement().use { statement -> statement.executeQuery("SELECT bool_and(ssl) FROM migrations_over_tls").use { it.next(); it.getBoolean(1) } } }

        assertThat(migratedOverTls).isTrue()
    }

    @AfterAll
    fun stopPostgres() {

        postgres.stop()
        offeringTls.stop()
    }

    private companion object {
        // The certificate and key the Postgres image ships, enough for the server to offer TLS.
        const val SNAKEOIL_CERTIFICATE = "/etc/ssl/certs/ssl-cert-snakeoil.pem"
        const val SNAKEOIL_KEY = "/etc/ssl/private/ssl-cert-snakeoil.key"
    }
}
