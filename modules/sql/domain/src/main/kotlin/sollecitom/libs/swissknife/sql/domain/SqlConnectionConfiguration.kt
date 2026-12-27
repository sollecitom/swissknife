package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Where the configuration of a SQL database client sits in the environment, under [root]: where and as whom it connects, and how its connection pool behaves.
 * Each setting with a default has it here, so the policy shows and any source can change it; durations carry their unit, such as `30s`.
 */
class SqlConnectionConfiguration(val root: String) {

    val url = EnvironmentKey.javaURI().required("$root.connection.url")
    val username = EnvironmentKey.name().required("$root.authentication.username")
    val password = EnvironmentKey.password().required("$root.authentication.password")

    /** How long opening a connection to the database may take before it fails. */
    val connectionTimeout = EnvironmentKey.duration().defaulted("$root.connection.timeout", defaultConnectionTimeout)

    /** How many connections the pool opens when it starts. */
    val poolInitialSize = EnvironmentKey.int().defaulted("$root.pool.initial.size", defaultPoolInitialSize)

    /** The most connections the pool holds at once; a caller asking for one more waits for one to be released. */
    val poolMaximumSize = EnvironmentKey.int().defaulted("$root.pool.maximum.size", defaultPoolMaximumSize)

    /** How long a caller waits for a free pooled connection before it fails, instead of waiting for ever on an exhausted pool. */
    val poolAcquireTimeout = EnvironmentKey.duration().defaulted("$root.pool.acquire.timeout", defaultPoolAcquireTimeout)

    /** How long a connection may stay idle in the pool before the pool closes it. */
    val poolMaximumIdleTime = EnvironmentKey.duration().defaulted("$root.pool.maximum.idle.time", defaultPoolMaximumIdleTime)

    /** The connection options set in [environment]. Refuses, naming every problem at once, a missing or invalid option and a key under [root] that names no setting here. */
    fun options(environment: Environment): SqlConnectionOptions {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = settings)
        val options = problems.options(environment)
        problems.refuseIfAny()
        return options!!
    }

    /**
     * The client's connection options, and its connection and pool settings, in [environment], each setting with a default at it unless the environment sets it.
     * Refuses, naming every problem at once, a missing option, a key under [root] that names no setting here, a value that isn't of its setting's type, a duration or size that isn't positive, and an initial size above the maximum size.
     */
    fun clientSettings(environment: Environment): SqlClientSettings {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = settings)
        val options = problems.options(environment)
        val connectionTimeout = problems.positive(connectionTimeout, environment)
        val poolInitialSize = problems.positive(poolInitialSize, environment)
        val poolMaximumSize = problems.positive(poolMaximumSize, environment)
        val poolAcquireTimeout = problems.positive(poolAcquireTimeout, environment)
        val poolMaximumIdleTime = problems.positive(poolMaximumIdleTime, environment)
        problems.problemIfAbove(poolInitialSize, poolMaximumSize)
        problems.refuseIfAny()
        return SqlClientSettings(options!!, connectionTimeout!!, poolInitialSize!!, poolMaximumSize!!, poolAcquireTimeout!!, poolMaximumIdleTime!!)
    }

    private val settings: Set<Key<*>> = setOf(url, username, password, connectionTimeout, poolInitialSize, poolMaximumSize, poolAcquireTimeout, poolMaximumIdleTime)

    private fun ConfigurationProblems.options(environment: Environment): SqlConnectionOptions? {

        val url = collecting { url(environment) }
        val username = collecting { username(environment) }
        val password = collecting { password(environment) }
        return when {
            url != null && username != null && password != null -> SqlConnectionOptions(schemeLessURI = url, user = username, password = password)
            else -> null
        }
    }

    @JvmName("positiveDuration")
    private fun ConfigurationProblems.positive(key: Key<Duration>, environment: Environment): Duration? = collecting { key(environment) }?.let { value ->
        value.takeIf { it.isPositive() } ?: null.also { add("'${key.name}' must be positive but was $value") }
    }

    @JvmName("positiveSize")
    private fun ConfigurationProblems.positive(key: Key<Int>, environment: Environment): Int? = collecting { key(environment) }?.let { value ->
        value.takeIf { it > 0 } ?: null.also { add("'${key.name}' must be positive but was $value") }
    }

    private fun ConfigurationProblems.problemIfAbove(initialSize: Int?, maximumSize: Int?) {

        if (initialSize != null && maximumSize != null && initialSize > maximumSize) {
            add("'${poolInitialSize.name}' must be at most '${poolMaximumSize.name}', $maximumSize, but was $initialSize")
        }
    }

    companion object {

        /** How long opening a connection may take, unless configured otherwise: the time the database driver's network layer allows by default, stated here so it shows. */
        val defaultConnectionTimeout: Duration = 30.seconds

        /** How many connections the pool opens when it starts, unless configured otherwise: the pool library's own default, stated here so it shows. */
        const val defaultPoolInitialSize: Int = 10

        /** The most connections the pool holds at once, unless configured otherwise: the pool library's own default, stated here so it shows. */
        const val defaultPoolMaximumSize: Int = 10

        /** How long a caller waits for a free pooled connection, unless configured otherwise: bounded, where the pool library would wait for ever. */
        val defaultPoolAcquireTimeout: Duration = 10.seconds

        /** How long a connection may stay idle in the pool, unless configured otherwise: the pool library's own default, stated here so it shows. */
        val defaultPoolMaximumIdleTime: Duration = 30.minutes
    }
}
