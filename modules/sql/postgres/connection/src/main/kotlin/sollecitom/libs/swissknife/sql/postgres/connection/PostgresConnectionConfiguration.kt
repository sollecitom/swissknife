package sollecitom.libs.swissknife.sql.postgres.connection

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Where the configuration of a connection to Postgres sits in the environment, under [root]: where and as whom it connects, the URL's query options, and how long opening a connection may take.
 * The URL's query options are the Postgres JDBC driver's, which it reads as they are, except the few that would break the timeouts here or point the connection elsewhere, refused naming why.
 * A key under [root] that names no setting here, or in [connection], is treated as [unknownKeys] says, by default reported, as [SqlConnectionConfiguration] explains.
 */
class PostgresConnectionConfiguration(val root: String, private val unknownKeys: UnknownKeys = UnknownKeys.Report) {

    /** Where and as whom the connection is made, under the same root and policy for unknown keys. */
    val connection = SqlConnectionConfiguration(root, unknownKeys)

    /**
     * How long the TCP connects of one attempt to open a connection may take together, in whole seconds, since the driver counts it so.
     * The driver counts one budget from the attempt's start, across every host of the URL, so the time a silent host takes counts too.
     */
    val connectionTimeout = EnvironmentKey.duration().defaulted("$root.connection.timeout", defaultConnectionTimeout)

    /**
     * How long each read may stay silent while a host's connection opens (TLS, start-up, authentication) before the attempt moves to the next host, in whole seconds, since the driver counts it so.
     * It ends where the connection is open: what bounds reads from then on is up to whoever uses the connection.
     */
    val responseTimeout = EnvironmentKey.duration().defaulted("$root.connection.response.timeout", defaultResponseTimeout)

    /**
     * How long opening one connection may take in all, in whole milliseconds: every host, TLS and authentication. A connection that opens slowly but steadily fails at this bound.
     * It's never derived from how long a caller waits for a pooled connection, since an opening serves the pool rather than one caller.
     */
    val loginTimeout = EnvironmentKey.duration().defaulted("$root.connection.login.timeout", defaultLoginTimeout)

    /** Every setting declared here and by [connection], for a configuration composing this one, which judges the keys under [root] against these and its own. */
    val keys: Set<Key<*>> = connection.keys + setOf(connectionTimeout, responseTimeout, loginTimeout)

    internal val settingNames = ConnectionSettingNames(configuration = this)

    /**
     * The connection configured in [environment], checked, and named [applicationName] in the server's sessions and logs unless the URL's `ApplicationName` names it.
     * [defaultSslMode] is the TLS mode when the URL asks for none, with no `sslmode`, and no `ssl` or `ssl=false`: whoever uses the connection decides it, as it decides [userRefusals], the URL options its own use overrides.
     * Refuses, naming every problem at once, a missing or invalid setting, a URL query option that's refused, user information in the URL, timeouts that contradict each other,
     * and a key under [root] that names no setting here if [unknownKeys] refuses them.
     */
    fun resolve(environment: Environment, applicationName: Name, defaultSslMode: PostgresSslMode, userRefusals: UrlOptionRefusals = UrlOptionRefusals.none): ResolvedPostgresConnection {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = keys, unknownKeys = unknownKeys)
        val resolved = resolve(environment, applicationName, defaultSslMode, problems, userRefusals)
        problems.reportAndRefuseIfAny()
        return resolved!!
    }

    /**
     * The connection configured in [environment], as [resolve] gives it, or nothing if it can't be resolved, recording each problem in [problems].
     * For a configuration composing this one: it leaves the keys under [root] that name no setting to the composer, which judges them against [keys] and its own.
     */
    fun resolve(environment: Environment, applicationName: Name, defaultSslMode: PostgresSslMode, problems: ConfigurationProblems, userRefusals: UrlOptionRefusals = UrlOptionRefusals.none): ResolvedPostgresConnection? {

        val options = connection.options(environment, problems)
        val connectionTimeout = problems.collecting { connectionTimeout(environment) }
        val responseTimeout = problems.collecting { responseTimeout(environment) }
        val loginTimeout = problems.collecting { loginTimeout(environment) }
        return problems.resolvedConnection(options, connectionTimeout, responseTimeout, loginTimeout, applicationName, defaultSslMode, userRefusals, settingNames)
    }

    companion object {

        /** How long the TCP connects of one attempt may take, unless configured otherwise. */
        val defaultConnectionTimeout: Duration = 5.seconds

        /** How long a read may stay silent while a connection opens, unless configured otherwise: long enough for a loaded server, short enough that moving past a silent host fits in the default connection timeout. */
        val defaultResponseTimeout: Duration = 2.seconds

        /** How long opening one connection may take, unless configured otherwise: room to move past silent hosts at the other defaults, then for a slow TLS handshake and authentication. */
        val defaultLoginTimeout: Duration = 15.seconds
    }
}
