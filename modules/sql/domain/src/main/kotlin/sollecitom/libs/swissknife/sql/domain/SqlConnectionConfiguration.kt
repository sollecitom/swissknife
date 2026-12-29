package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys

/**
 * Where a SQL database's connection options sit in the environment, under [root]: where the database is and as whom to connect.
 * A key under [root] that names no setting here is treated as [unknownKeys] says: by default reported, since other software sets keys under a name like `postgres` (Kubernetes service links set `POSTGRES_PORT` and `POSTGRES_SERVICE_HOST`, the Postgres image reads `POSTGRES_PASSWORD`).
 * How a client connects and pools connections is declared by the configuration composing this one for its database, such as `PostgresConnectionConfiguration`.
 */
class SqlConnectionConfiguration(val root: String, private val unknownKeys: UnknownKeys = UnknownKeys.Report) {

    /** Where the database is, without a scheme, such as `postgresql://host:5432/name?sslmode=require`. */
    val url = EnvironmentKey.javaURI().required("$root.connection.url")
    val username = EnvironmentKey.name().required("$root.authentication.username")
    val password = EnvironmentKey.password().required("$root.authentication.password")

    /** Every setting declared here, for a configuration composing this one, which judges the keys under [root] against these and its own. */
    val keys: Set<Key<*>> = setOf(url, username, password)

    /** The connection options set in [environment]. Refuses, naming every problem at once, a missing or invalid option, and a key under [root] that names no setting here if [unknownKeys] refuses them. */
    fun options(environment: Environment): SqlConnectionOptions {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = keys, unknownKeys = unknownKeys)
        val options = problems.options(environment)
        problems.reportAndRefuseIfAny()
        return options!!
    }

    /**
     * The connection options set in [environment], or nothing if they can't be read, recording each problem in [problems].
     * For a configuration composing this one: it leaves the keys under [root] that name no setting to the composer, which judges them against [keys] and its own, since judging them here would refuse the composer's.
     */
    fun options(environment: Environment, problems: ConfigurationProblems): SqlConnectionOptions? = problems.options(environment)

    private fun ConfigurationProblems.options(environment: Environment): SqlConnectionOptions? {

        val url = collecting { url(environment) }
        val username = collecting { username(environment) }
        val password = collecting { password(environment) }
        return when {
            url != null && username != null && password != null -> SqlConnectionOptions(schemeLessURI = url, user = username, password = password)
            else -> null
        }
    }

    companion object
}
