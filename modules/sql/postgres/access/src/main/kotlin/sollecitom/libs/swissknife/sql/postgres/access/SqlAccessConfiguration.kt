package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.KeyType
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.extensions.concurrency.VirtualThreads
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionConfiguration
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolInitialSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumLifetime
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.SocketTimeout
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.TransactionIdleTimeout
import kotlin.time.Duration

/**
 * Where a [SqlClient]'s configuration sits in the environment, under [root]: the connection's, as [connection] declares it, and the client's own pool and bounds.
 * A key under [root] that names no setting here or in [connection] is treated as [unknownKeys] says, by default reported.
 */
class SqlAccessConfiguration(val root: String, private val unknownKeys: UnknownKeys = UnknownKeys.Report) {

    /** Where and as whom the client connects, and how long opening a connection may take, under the same root and policy for unknown keys. */
    val connection = PostgresConnectionConfiguration(root, unknownKeys)

    /** The most connections the pool holds; unset, it's derived: 10, or [poolInitialSize] if larger. */
    val poolMaximumSize = EnvironmentKey.int().optional("$root.pool.maximum.size")
    val poolAcquireTimeout = EnvironmentKey.duration().defaulted("$root.pool.acquire.timeout", defaults.poolAcquireTimeout)
    /** How many connections the pool opens at first use; unset, it's derived: 10, or [poolMaximumSize] if smaller. */
    val poolInitialSize = EnvironmentKey.int().optional("$root.pool.initial.size")
    val poolMinimumIdle = EnvironmentKey.int().defaulted("$root.pool.minimum.idle", defaults.poolMinimumIdle)
    val poolIdleTimeout = EnvironmentKey.duration().defaulted("$root.pool.idle.timeout", defaults.poolIdleTimeout)
    /** A duration of at least 30s, or `unlimited`, the default. */
    val poolMaximumLifetime = KeyType<PoolMaximumLifetime> { text -> if (text == UNLIMITED) PoolMaximumLifetime.Unlimited else PoolMaximumLifetime.Limited(Duration.parse(text)) }.defaulted("$root.pool.maximum.lifetime", defaults.poolMaximumLifetime)
    val statementTimeout = EnvironmentKey.duration().defaulted("$root.statement.timeout", defaults.statementTimeout)
    /** A duration, or `off`; unset, the client leaves the server's own setting alone. */
    val transactionIdleTimeout = KeyType<TransactionIdleTimeout> { text -> if (text == OFF) TransactionIdleTimeout.Off else TransactionIdleTimeout.Limited(Duration.parse(text)) }.defaulted("$root.transaction.idle.timeout", defaults.transactionIdleTimeout)
    /** A duration above [statementTimeout]; unset, it's derived: [statementTimeout] plus 10s. */
    val socketTimeout = EnvironmentKey.duration().optional("$root.socket.timeout")
    val fetchSize = EnvironmentKey.int().defaulted("$root.fetch.size", defaults.fetchSize)

    /** Every setting declared here and by [connection]. */
    val keys: Set<Key<*>> = connection.keys + setOf(poolMaximumSize, poolAcquireTimeout, poolInitialSize, poolMinimumIdle, poolIdleTimeout, poolMaximumLifetime, statementTimeout, transactionIdleTimeout, socketTimeout, fetchSize)

    internal val settingNames = ClientSettingNames(root)

    /**
     * A new client of the database configured in [environment], named [applicationName] in the server's sessions and logs unless the URL's `ApplicationName` names it, running its blocking calls on [dispatcher].
     * Refuses, naming every problem at once, what [clientSettings] refuses, and a URL option or key the connection refuses.
     */
    fun newClient(environment: Environment, applicationName: Name, dispatcher: CoroutineDispatcher = Dispatchers.VirtualThreads): SqlClient {

        val (connection, settings) = resolve(environment, applicationName)
        return PooledSqlClient.of(connection, settings, applicationName, dispatcher)
    }

    /** The client's settings in [environment], checked, each against the others; printable, since they hold no secret. */
    fun clientSettings(environment: Environment): SqlClientSettings = resolve(environment, Name(SETTINGS_ONLY)).second

    private fun resolve(environment: Environment, applicationName: Name): Pair<ResolvedPostgresConnection, SqlClientSettings> {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = keys, unknownKeys = unknownKeys)
        val resolved = connection.resolve(environment, applicationName, defaultSslMode = PostgresSslMode.Disable, problems = problems, userRefusals = ClientUrlOptionRefusals(settingNames))
        val settings = problems.checkedClientSettings(
            connection = resolved?.settings,
            poolMaximumSize = if (poolMaximumSize.isSetIn(environment)) problems.collecting { poolMaximumSize(environment) }?.let(PoolMaximumSize::Configured) else PoolMaximumSize.Derived,
            poolInitialSize = if (poolInitialSize.isSetIn(environment)) problems.collecting { poolInitialSize(environment) }?.let(PoolInitialSize::Configured) else PoolInitialSize.Derived,
            poolMinimumIdle = problems.collecting { poolMinimumIdle(environment) },
            poolAcquireTimeout = problems.collecting { poolAcquireTimeout(environment) },
            poolIdleTimeout = problems.collecting { poolIdleTimeout(environment) },
            poolMaximumLifetime = problems.collecting { poolMaximumLifetime(environment) },
            statementTimeout = problems.collecting { statementTimeout(environment) },
            transactionIdleTimeout = problems.collecting { transactionIdleTimeout(environment) },
            socketTimeout = if (socketTimeout.isSetIn(environment)) problems.collecting { socketTimeout(environment) }?.let(SocketTimeout::Configured) else SocketTimeout.Derived,
            fetchSize = problems.collecting { fetchSize(environment) },
            names = settingNames,
        )
        problems.reportAndRefuseIfAny()
        return resolved!! to settings!!
    }

    private companion object {
        val defaults = SqlClientSettings()
        const val UNLIMITED = "unlimited"
        const val OFF = "off"
        // The name a connection resolved only to read the client's settings carries; it never connects.
        const val SETTINGS_ONLY = "sql-client-settings"
    }
}

/** The names the client's problems give its settings: their keys under the root, or under `<root>` for a client made in code, as the documentation writes them. */
internal class ClientSettingNames(root: String) {

    val poolMaximumSize = "$root.pool.maximum.size"
    val poolAcquireTimeout = "$root.pool.acquire.timeout"
    val poolInitialSize = "$root.pool.initial.size"
    val poolMinimumIdle = "$root.pool.minimum.idle"
    val poolIdleTimeout = "$root.pool.idle.timeout"
    val poolMaximumLifetime = "$root.pool.maximum.lifetime"
    val statementTimeout = "$root.statement.timeout"
    val transactionIdleTimeout = "$root.transaction.idle.timeout"
    val socketTimeout = "$root.socket.timeout"
    val fetchSize = "$root.fetch.size"

    companion object {

        /** The names under `<root>`, as the documentation writes them. */
        fun documented() = ClientSettingNames(root = "<root>")
    }
}
