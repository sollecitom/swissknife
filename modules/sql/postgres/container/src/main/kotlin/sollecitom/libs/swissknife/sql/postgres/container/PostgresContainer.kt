package sollecitom.libs.swissknife.sql.postgres.container

import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.postgres.access.SqlClient
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings
import sollecitom.libs.swissknife.sql.postgres.access.of
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionSettings
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection
import sollecitom.libs.swissknife.sql.postgres.container.PostgresDockerContainer.Companion.defaultImageVersion
import org.testcontainers.containers.Network
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.postgresql.PostgreSQLContainer.POSTGRESQL_PORT
import org.testcontainers.utility.DockerImageName
import java.net.URI

private const val POSTGRES_NETWORK_ALIAS = "postgres"

fun newPostgresContainer(databaseName: String = "db", username: String = "user", password: String = "password", network: Network? = null, postgresVersion: String = defaultImageVersion): PostgresDockerContainer {

    return PostgresDockerContainer(imageVersion = postgresVersion).withDatabaseName(databaseName).withUsername(username).withPassword(password).also { container -> network?.let { container.withNetwork(network).withNetworkAliases(POSTGRES_NETWORK_ALIAS) } }
}

/**
 * Wraps testcontainers' [PostgreSQLContainer] via composition rather than inheritance. testcontainers 2.x
 * dropped the `<SELF>` type parameter, so subclassing would lose the fluent self-typed return values; composing
 * lets us keep our own fluent API while staying on the supported (non-deprecated) class.
 */
class PostgresDockerContainer(imageName: DockerImageName = DockerImageName.parse(defaultImageName), imageVersion: String = defaultImageVersion) : AutoCloseable {

    private val container: PostgreSQLContainer = PostgreSQLContainer(imageName.withVersion(imageVersion))
    private val serverSettings = mutableListOf<Pair<String, String>>()

    /** The image the container runs: the default version's is pinned by its digest. */
    val dockerImageName: String get() = container.dockerImageName

    fun withDatabaseName(name: String): PostgresDockerContainer = also { container.withDatabaseName(name) }

    fun withUsername(value: String): PostgresDockerContainer = also { container.withUsername(value) }

    fun withPassword(value: String): PostgresDockerContainer = also { container.withPassword(value) }

    fun withNetwork(network: Network): PostgresDockerContainer = also { container.withNetwork(network) }

    fun withNetworkAliases(vararg aliases: String): PostgresDockerContainer = also { container.withNetworkAliases(*aliases) }

    /** Starts the server with [settings] added to those given before, each a server setting's name and its value, such as `"ssl" to "on"`; called before [start]. */
    fun withServerSettings(vararg settings: Pair<String, String>): PostgresDockerContainer = also {
        serverSettings += settings
        container.withCommand(*serverCommand(serverSettings).toTypedArray())
    }

    fun start() = container.start()

    fun stop() = container.stop()

    override fun close() = stop()

    val host: String get() = container.host

    val databaseName: String get() = container.databaseName

    val username: String get() = container.username

    val password: String get() = container.password

    fun getMappedPort(port: Int): Int = container.getMappedPort(port)

    fun createUser(name: Name, password: Password): SqlConnectionOptions {

        require(name.value.matches(SQL_IDENTIFIER)) { "User name '${name.value}' must be a plain lowercase SQL identifier" }
        val quotedPassword = password.value.replace("'", "''")
        val statements = """
            CREATE ROLE ${name.value} LOGIN PASSWORD '$quotedPassword';
            GRANT CONNECT ON DATABASE $databaseName TO ${name.value};
            GRANT USAGE ON SCHEMA public TO ${name.value};
            REVOKE CREATE ON SCHEMA public FROM PUBLIC;
            GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO ${name.value};
            GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO ${name.value};
            ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${name.value};
            ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO ${name.value};
        """.trimIndent()
        val result = container.execInContainer("psql", "-v", "ON_ERROR_STOP=1", "-U", username, "-d", databaseName, "-c", statements)
        check(result.exitCode == 0) { "Failed to create user ${name.value}: ${result.stderr}" }
        return connectionOptions(name, password)
    }

    fun connectionOptions(username: Name = this.username.let(::Name), password: Password = this.password.let(::Password)): SqlConnectionOptions {

        val schemeLessURI = "postgresql://$host:${getMappedPort(POSTGRESQL_PORT)}/${databaseName}".let(URI::create)
        return SqlConnectionOptions(schemeLessURI, username, password)
    }

    /**
     * A connection to the database at [options], this container's own by default, named [applicationName] in the server's sessions, and opened within [settings]' timeouts,
     * in [defaultSslMode] when the URL asks for no TLS mode.
     */
    fun resolvedConnection(applicationName: Name, defaultSslMode: PostgresSslMode, options: SqlConnectionOptions = connectionOptions(), settings: PostgresConnectionSettings = PostgresConnectionSettings()): ResolvedPostgresConnection = ResolvedPostgresConnection.of(options, settings, applicationName, defaultSslMode)

    /**
     * A new client of the database at [options], this container's own by default, named [applicationName] in the server's sessions, within [settings]; its owner closes it, one per test class.
     * By default its pool warms one connection at first use, not a service's ten, since a test's client often runs a few statements.
     */
    fun newSqlClient(applicationName: Name, options: SqlConnectionOptions = connectionOptions(), settings: SqlClientSettings = SqlClientSettings(poolInitialSize = SqlClientSettings.PoolInitialSize.Configured(1))): SqlClient = SqlClient.of(options, settings, applicationName)

    // The image's server with Testcontainers' own setting, which skips flushing to disk, then [settings].
    private fun serverCommand(settings: List<Pair<String, String>>) = listOf("postgres", "-c", "fsync=off") + settings.flatMap { (name, value) -> listOf("-c", "$name=$value") }

    companion object {
        private val SQL_IDENTIFIER = Regex("[a-z_][a-z0-9_]*")
        const val defaultImageName = "postgres"
        const val defaultImageVersion = "19"
        // The default image's default version, so a tag pushed again can't change what tests run.
        private const val defaultImageDigest = "sha256:a3b48114862b375a73475637947e96ac529f8833eb805f85e9b3c7257e5f03e8"

        private fun DockerImageName.withVersion(version: String) = when {
            unversionedPart == defaultImageName && version == defaultImageVersion -> DockerImageName.parse("$unversionedPart@$defaultImageDigest")
            else -> withTag(version)
        }
    }
}

fun PostgresDockerContainer.withNetworkAndAliases(network: Network, vararg aliases: String = arrayOf(POSTGRES_NETWORK_ALIAS)) = withNetwork(network).withNetworkAliases(*aliases)

val PostgresDockerContainer.networkAlias: String get() = POSTGRES_NETWORK_ALIAS

val PostgresDockerContainer.Companion.PORT: Int get() = POSTGRESQL_PORT
