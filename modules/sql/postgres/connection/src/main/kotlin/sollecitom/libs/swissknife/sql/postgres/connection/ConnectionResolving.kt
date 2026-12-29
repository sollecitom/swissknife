package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.PGProperty
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.NotAccepted
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import java.net.URI
import java.net.URLDecoder
import kotlin.text.Charsets.UTF_8
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * Resolves a connection from what was read, recording each problem: one function for every way a connection is resolved, so one read from an environment and one built in code are checked alike.
 * An input is nothing when reading it already failed, recording why; the checks that need it are skipped, and every other check still runs.
 */
internal fun ConfigurationProblems.resolvedConnection(options: SqlConnectionOptions?, connectionTimeout: Duration?, responseTimeout: Duration?, loginTimeout: Duration?, applicationName: Name, defaultSslMode: PostgresSslMode, userRefusals: UrlOptionRefusals, names: ConnectionSettingNames): ResolvedPostgresConnection? {

    val url = options?.schemeLessURI?.let { connectionUrl(it, defaultSslMode, names) }
    val acceptsTheOptions = url?.let { acceptsTheOptionsOf(it, userRefusals, names) } ?: false
    val settings = settings(connectionTimeout, responseTimeout, loginTimeout, url, names)
    return when {
        options != null && url != null && acceptsTheOptions && settings != null -> ResolvedPostgresConnection(options, settings, url.clientProperties(settings, applicationName))
        else -> null
    }
}

// The URL's hosts and query options, read as the driver reads them, or nothing, recording why, if the URL carries user information.
private fun ConfigurationProblems.connectionUrl(uri: URI, defaultSslMode: PostgresSslMode, names: ConnectionSettingNames): ConnectionUrl? {

    if (uri.scheme !in POSTGRES_SCHEMES) { return null.also { add(NotAccepted(setting = names.url, reason = "must start with postgresql:// or postgres://, the schemes Postgres's own clients read")) } }
    // Split as the driver splits the URL, never as a URI: the hosts end at the path, and the options run from the first `?` to the end, a `#` and what follows included.
    val text = uri.toString()
    // With no hosts, the driver connects to its default host.
    val authority = text.substringBefore('?').substringAfter("//", missingDelimiterValue = "").substringBefore('/')
    // The driver reads user information as part of the host, so a password there could reach a connection failure's message.
    if ('@' in authority) { return null.also { add(NotAccepted(setting = names.url, reason = "carries user information, which the driver would read as part of the host: set '${names.username}' and '${names.password}' instead")) } }
    val hosts = authority.split(',').size
    // The driver decodes each option's value but not its name.
    val options = text.substringAfter('?', missingDelimiterValue = "").split('&').filter(String::isNotEmpty).map { option -> option.substringBefore('=') to URLDecoder.decode(option.substringAfter('=', missingDelimiterValue = ""), UTF_8) }
    return ConnectionUrl(hosts, options, defaultSslMode)
}

private fun ConfigurationProblems.acceptsTheOptionsOf(url: ConnectionUrl, userRefusals: UrlOptionRefusals, names: ConnectionSettingNames): Boolean {

    val refused = RefusedUrlOptions(names)
    val problems = url.options.mapNotNull { (name, value) -> (refused.reasonFor(name) ?: userRefusals.reasonFor(name, value))?.let { NotAccepted(setting = names.urlOption(name), reason = it) } }.distinct()
    problems.forEach(::add)
    return problems.isEmpty()
}

// The timeouts, each checked alone and then against the others for the URL's hosts, or nothing, recording why, if any is refused.
private fun ConfigurationProblems.settings(connectionTimeout: Duration?, responseTimeout: Duration?, loginTimeout: Duration?, url: ConnectionUrl?, names: ConnectionSettingNames): PostgresConnectionSettings? {

    val connection = connectionTimeout?.let { inWholeSeconds(it, names.connectionTimeout) }
    val response = responseTimeout?.let { inWholeSeconds(it, names.responseTimeout) }
    val login = loginTimeout?.let { inWholeMilliseconds(it, names.loginTimeout) }
    if (connection == null || response == null || login == null || url == null) { return null }
    val settings = PostgresConnectionSettings(connectionTimeout = connection, responseTimeout = response, loginTimeout = login)
    val problems = listOfNotNull(settings.lastHostWithoutTimeToConnect(url, names), settings.loginEndingBeforeTheLastHost(url, names))
    problems.forEach(::add)
    return settings.takeIf { problems.isEmpty() }
}

// The driver counts these timeouts in whole seconds.
private fun ConfigurationProblems.inWholeSeconds(timeout: Duration, setting: String): Duration? = when {
    timeout in wholeSecondTimeouts && timeout == timeout.inWholeSeconds.seconds -> timeout
    else -> null.also { add(OutOfRange(setting = setting, value = timeout.toString(), accepts = "a whole number of seconds, at least ${wholeSecondTimeouts.start} and at most ${wholeSecondTimeouts.endInclusive.inWholeSeconds}s, the most the driver takes")) }
}

private fun ConfigurationProblems.inWholeMilliseconds(timeout: Duration, setting: String): Duration? = when {
    timeout in durationsInWholeMilliseconds && timeout == timeout.inWholeMilliseconds.milliseconds -> timeout
    else -> null.also { add(OutOfRange(setting = setting, value = timeout.toString(), accepts = "a whole number of milliseconds, at least ${durationsInWholeMilliseconds.start} and at most ${durationsInWholeMilliseconds.endInclusive}")) }
}

/*
 * The driver gives one attempt's TCP connects one budget, counted from the attempt's start, so each silent host before the last spends its response timeouts from it.
 * Without time left, the last host's connect gets the driver's floor of 1ms, which fails on any real network.
 */
private fun PostgresConnectionSettings.lastHostWithoutTimeToConnect(url: ConnectionUrl, names: ConnectionSettingNames): ConfigurationProblem? {

    val spentBeforeTheLastHost = responseTimeout * ((url.hosts - 1) * url.responseTimeoutsPerSilentHost)
    if (connectionTimeout > spentBeforeTheLastHost) { return null }
    return OutOfRange(setting = names.connectionTimeout, value = connectionTimeout.toString(), accepts = "more than $spentBeforeTheLastHost, the time silent hosts can take before the last one connects: '${names.responseTimeout}', $responseTimeout, for each of the ${url.hosts - 1} hosts before the last${url.retriesPhrase()}")
}

// The login timeout bounds the whole opening, so it must outlast the worst case before the last host's own handshake starts.
private fun PostgresConnectionSettings.loginEndingBeforeTheLastHost(url: ConnectionUrl, names: ConnectionSettingNames): ConfigurationProblem? {

    val worstCaseBeforeTheLastHandshake = connectionTimeout + responseTimeout * (url.hosts * url.responseTimeoutsPerSilentHost)
    if (loginTimeout > worstCaseBeforeTheLastHandshake) { return null }
    return OutOfRange(setting = names.loginTimeout, value = loginTimeout.toString(), accepts = "more than $worstCaseBeforeTheLastHandshake, the time opening can take before the last host's handshake: '${names.connectionTimeout}', $connectionTimeout, and '${names.responseTimeout}', $responseTimeout, for each of the ${url.hosts} hosts${url.retriesPhrase()}")
}

private fun ConnectionUrl.retriesPhrase() = if (responseTimeoutsPerSilentHost > 1) ", twice each, since the TLS mode ${sslMode.driverName} tries each host again in the other TLS mode" else ""

// The driver reads only the first; libpq reads both, and the R2DBC driver read the second too, so the client passes the driver the first for either.
internal val POSTGRES_SCHEMES = setOf("postgresql", "postgres")

// The timeouts the driver takes in whole seconds in an `Int`, from the least it can wait without reading 0 as no timeout at all.
private val wholeSecondTimeouts: ClosedRange<Duration> = 1.seconds..Int.MAX_VALUE.seconds

/**
 * A connection URL's host count and query options, each option's name as given and its value decoded, as the driver reads them.
 * [defaultSslMode] is the TLS mode when the URL asks for none: no `sslmode`, and no `ssl` or `ssl=false`.
 */
internal class ConnectionUrl(val hosts: Int, val options: List<Pair<String, String>>, private val defaultSslMode: PostgresSslMode) {

    private val valuesByName = options.toMap()

    // As the driver reads them: any sslmode, or an ssl other than false, which it reads as verify-full when it's true or empty, and refuses to connect with otherwise.
    private val asksForATlsMode = valueOf(PGProperty.SSL_MODE.getName()) != null || valueOf(PGProperty.SSL.getName())?.equals(false.toString(), ignoreCase = true) == false

    /** The TLS mode that applies, read as the driver reads it: the URL's sslmode, in any case; `verify-full` when the URL's ssl asks for TLS; otherwise [defaultSslMode]. */
    val sslMode: PostgresSslMode = valueOf(PGProperty.SSL_MODE.getName())?.let { mode -> PostgresSslMode.entries.firstOrNull { it.driverName.equals(mode, ignoreCase = true) } }
        ?: if (asksForATlsMode) PostgresSslMode.VerifyFull else defaultSslMode

    /** How many response timeouts a silent host can spend: two when the TLS mode tries the host again in the other mode, from the same budget, and one otherwise. */
    val responseTimeoutsPerSilentHost: Int = if (sslMode in TLS_MODES_TRYING_TWICE) 2 else 1

    /** The value of the option [name], if the URL gives it. */
    fun valueOf(name: String): String? = valuesByName[name]

    /**
     * The driver properties set beside the URL's options: the timeouts in [settings] and the connect executor;
     * [applicationName] when the URL gives none, and the default TLS mode when the URL asks for none.
     */
    fun clientProperties(settings: PostgresConnectionSettings, applicationName: Name): Map<String, String> = buildMap {
        put(PGProperty.CONNECT_TIMEOUT.getName(), settings.connectionTimeout.inWholeSeconds.toString())
        put(PGProperty.SOCKET_TIMEOUT.getName(), settings.responseTimeout.inWholeSeconds.toString())
        put(PGProperty.LOGIN_TIMEOUT.getName(), settings.loginTimeout.inDriverSeconds())
        put(PGProperty.CONNECT_EXECUTOR.getName(), VirtualThreadConnectExecutor::class.java.name)
        if (PGProperty.APPLICATION_NAME.getName() !in valuesByName) { put(PGProperty.APPLICATION_NAME.getName(), applicationName.value) }
        if (!asksForATlsMode) { put(PGProperty.SSL_MODE.getName(), defaultSslMode.driverName) }
    }

    // The driver parses its login timeout as seconds in a float and truncates it to milliseconds, so it may wait a millisecond less, or a few for timeouts of hours.
    private fun Duration.inDriverSeconds() = "${inWholeMilliseconds / 1000}.${(inWholeMilliseconds % 1000).toString().padStart(3, '0')}"

    private companion object {
        val TLS_MODES_TRYING_TWICE = setOf(PostgresSslMode.Prefer, PostgresSslMode.Allow)
    }
}
