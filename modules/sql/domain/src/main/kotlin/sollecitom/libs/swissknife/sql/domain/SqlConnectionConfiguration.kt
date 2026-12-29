package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.SetTwice
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import java.net.URI
import java.net.URLDecoder
import java.time.format.DateTimeParseException
import kotlin.text.Charsets.UTF_8
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

/**
 * Where the configuration of a SQL database client sits in the environment, under [root]: where and as whom it connects, and how long it waits.
 * Each setting with a default has it here, so the policy shows and any source can change it; durations carry their unit, such as `5s`, between `1ms` and `Int.MAX_VALUE` milliseconds.
 * A key under [root] that names no setting here is treated as [unknownKeys] says: by default reported, since other software sets keys under a name like `postgres` (Kubernetes service links set `POSTGRES_PORT` and `POSTGRES_SERVICE_HOST`, the Postgres image reads `POSTGRES_PASSWORD`).
 */
class SqlConnectionConfiguration(val root: String, private val unknownKeys: UnknownKeys = UnknownKeys.Report) {

    /** Where the database is, without a scheme, such as `postgresql://host:5432/name?sslmode=require`. Its query options that have a setting here (`connectTimeout`, `maxSize`, `maxAcquireTime`) apply when that setting isn't set, and are refused when it is. */
    val url = EnvironmentKey.javaURI().required("$root.connection.url")
    val username = EnvironmentKey.name().required("$root.authentication.username")
    val password = EnvironmentKey.password().required("$root.authentication.password")

    /**
     * How long opening the TCP connection to the database may take before it fails; it doesn't bound the rest of getting a connection (TLS, authentication).
     * Getting a pooled connection, opening it included, is bounded by the [poolAcquireTimeout], so a connection timeout longer than that never fires.
     */
    val connectionTimeout = EnvironmentKey.duration().defaulted("$root.connection.timeout", defaultConnectionTimeout)

    /**
     * The most connections the pool holds at once; a caller asking for one more waits for one to be released.
     * Unset, here and in the URL, the pool derives it: 10, or the initial size if a customizer or the URL sets a larger one.
     */
    val poolMaximumSize: Key<Int?> = EnvironmentKey.int().optional("$root.pool.maximum.size")

    /** How long a caller waits for a pooled connection, opening a new one included, before it fails, instead of waiting for ever on an exhausted pool. */
    val poolAcquireTimeout = EnvironmentKey.duration().defaulted("$root.pool.acquire.timeout", defaultPoolAcquireTimeout)

    /** Every setting declared here, for a configuration composing this one, which judges the keys under [root] against these and its own. */
    val keys: Set<Key<*>> = setOf(url, username, password, connectionTimeout, poolMaximumSize, poolAcquireTimeout)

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

    /**
     * The client's connection options and settings in [environment], each setting with a default at it unless the environment or the URL's query options set it.
     * Refuses, naming every problem at once, a missing option, a value that isn't of its setting's type or is out of its range, a setting given both by its key and by a URL query option, and a key under [root] that names no setting here if [unknownKeys] refuses them.
     */
    fun clientSettings(environment: Environment): SqlClientSettings {

        val problems = ConfigurationProblems()
        problems.addUnknownKeys(environment, root = root, settings = keys, unknownKeys = unknownKeys)
        val options = problems.options(environment)
        val urlOptions = options?.schemeLessURI?.queryOptions().orEmpty()
        val connectionTimeout = problems.settingOrUrlOption(connectionTimeout, CONNECT_TIMEOUT_OPTION, urlOptions, environment, durationsInWholeMilliseconds, ::parseIsoDuration)
        val poolMaximumSize = problems.poolMaximumSize(environment, urlOptions)
        val poolAcquireTimeout = problems.settingOrUrlOption(poolAcquireTimeout, MAX_ACQUIRE_TIME_OPTION, urlOptions, environment, durationsInWholeMilliseconds, ::parseIsoDuration)
        problems.reportAndRefuseIfAny()
        return SqlClientSettings(options!!, connectionTimeout!!, poolMaximumSize!!, poolAcquireTimeout!!)
    }

    private fun ConfigurationProblems.poolMaximumSize(environment: Environment, urlOptions: Map<String, String>): SqlClientSettings.PoolMaximumSize? = when {
        !poolMaximumSize.isSetIn(environment) && MAX_SIZE_OPTION !in urlOptions -> SqlClientSettings.PoolMaximumSize.DerivedByThePool
        else -> settingOrUrlOption(poolMaximumSizeWhenSet, MAX_SIZE_OPTION, urlOptions, environment, positiveSizes, String::toIntOrNull)?.let(SqlClientSettings.PoolMaximumSize::Configured)
    }

    // The same setting, read only once the environment or the URL is known to set it.
    private val poolMaximumSizeWhenSet = EnvironmentKey.int().required(poolMaximumSize.name)

    private fun ConfigurationProblems.options(environment: Environment): SqlConnectionOptions? {

        val url = collecting { url(environment) }
        val username = collecting { username(environment) }
        val password = collecting { password(environment) }
        return when {
            url != null && username != null && password != null -> SqlConnectionOptions(schemeLessURI = url, user = username, password = password)
            else -> null
        }
    }

    private fun <VALUE : Comparable<VALUE>> ConfigurationProblems.settingOrUrlOption(key: Key<VALUE>, option: String, urlOptions: Map<String, String>, environment: Environment, accepted: ClosedRange<VALUE>, parse: (String) -> VALUE?): VALUE? {

        val inUrl = urlOptions[option] ?: return within(key, environment, accepted)
        val name = "${url.name}?$option"
        if (key.isSetIn(environment)) {
            return null.also { add(SetTwice(setting = key.name, otherName = name)) }
        }
        val value = parse(inUrl) ?: return null.also { add(InvalidValue(setting = name)) }
        return when (value) {
            in accepted -> value
            else -> null.also { add(OutOfRange(setting = name, value = inUrl, accepts = "at least ${accepted.start} and at most ${accepted.endInclusive}")) }
        }
    }

    private fun URI.queryOptions(): Map<String, String> = rawQuery?.split("&")?.filter(String::isNotEmpty)?.associate { option ->
        val (name, value) = option.split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        URLDecoder.decode(name, UTF_8) to URLDecoder.decode(value, UTF_8)
    }.orEmpty()

    // The URL's query options are R2DBC's, whose durations are ISO-8601, such as `PT5S`.
    private fun parseIsoDuration(value: String): Duration? = try {
        java.time.Duration.parse(value).toKotlinDuration()
    } catch (_: DateTimeParseException) {
        null
    }

    companion object {

        /** How long opening the TCP connection may take, unless configured otherwise: shorter than the [defaultPoolAcquireTimeout], so a connection that can't open fails as such, before the wait for it does. */
        val defaultConnectionTimeout: Duration = 5.seconds

        /** How long a caller waits for a pooled connection, unless configured otherwise: bounded, where the pool library would wait for ever. */
        val defaultPoolAcquireTimeout: Duration = 10.seconds

        // The pool sizes a pool accepts.
        private val positiveSizes: IntRange = 1..Int.MAX_VALUE

        // R2DBC's names for the URL query options that have a setting here.
        private const val CONNECT_TIMEOUT_OPTION = "connectTimeout"
        private const val MAX_SIZE_OPTION = "maxSize"
        private const val MAX_ACQUIRE_TIME_OPTION = "maxAcquireTime"
    }
}
