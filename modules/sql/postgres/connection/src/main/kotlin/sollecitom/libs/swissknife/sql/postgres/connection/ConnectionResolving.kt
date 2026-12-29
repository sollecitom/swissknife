package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.PGProperty
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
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
internal fun ConfigurationProblems.resolvedConnection(options: SqlConnectionOptions?, connectionTimeout: Duration?, responseTimeout: Duration?, loginTimeout: Duration?, applicationName: Name, names: ConnectionSettingNames): ResolvedPostgresConnection? {

    require(OptionValue.ApplicationName.refusals(applicationName.value).isEmpty()) { "the application name '${applicationName.value}' ${OptionValue.ApplicationName.refusals(applicationName.value).single()}" }
    val url = options?.schemeLessURI?.let { connectionUrl(it, names) }
    val acceptsTheOptions = url?.let { acceptsTheOptionsOf(it, names) } ?: false
    val settings = settings(connectionTimeout, responseTimeout, loginTimeout, url, names)
    return when {
        options != null && url != null && acceptsTheOptions && settings != null -> ResolvedPostgresConnection(options, settings, url.clientProperties(settings, applicationName))
        else -> null
    }
}

// The URL's hosts and query options, read as the driver reads them, or nothing, recording why, if the driver couldn't read them.
private fun ConfigurationProblems.connectionUrl(uri: URI, names: ConnectionSettingNames): ConnectionUrl? {

    val authority = uri.rawAuthority
    // The driver reads a `#` as part of the last option's value, where a URI reads it as the start of a fragment.
    if (authority == null || uri.rawFragment != null) { return null.also { add(InvalidValue(setting = names.url)) } }
    // The driver reads user information as part of the host, so a password there could reach a connection failure's message.
    if ('@' in authority) { return null.also { add(NotAccepted(setting = names.url, reason = "carries user information, which the driver would read as part of the host: set '${names.username}' and '${names.password}' instead")) } }
    val hosts = authority.split(',').size
    // The driver decodes each option's value but not its name.
    val options = uri.rawQuery.orEmpty().split('&').filter(String::isNotEmpty).map { option -> option.substringBefore('=') to URLDecoder.decode(option.substringAfter('=', missingDelimiterValue = ""), UTF_8) }
    return ConnectionUrl(hosts, options)
}

private fun ConfigurationProblems.acceptsTheOptionsOf(url: ConnectionUrl, names: ConnectionSettingNames): Boolean {

    val classification = UrlOptionClassification(names)
    val problems = url.repeatedOptions().map { NotAccepted(setting = names.urlOption(it), reason = "is given more than once") } + url.options.flatMap { (name, value) -> classification.refusals(name, value).map { NotAccepted(setting = names.urlOption(name), reason = it) } }
    problems.forEach(::add)
    return problems.isEmpty()
}

private fun UrlOptionClassification.refusals(name: String, value: String): List<String> = when (val verdict = verdictOn(name)) {
    is UrlOptionVerdict.Accepted -> verdict.value.refusals(value)
    is UrlOptionVerdict.Refused -> listOf(verdict.reason)
    is UrlOptionVerdict.Unknown -> listOf(verdict.reason)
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
    else -> null.also { add(OutOfRange(setting = setting, value = timeout.toString(), accepts = "a whole number of seconds, at least ${wholeSecondTimeouts.start} and at most ${wholeSecondTimeouts.endInclusive}")) }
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

private fun ConnectionUrl.retriesPhrase() = if (responseTimeoutsPerSilentHost > 1) ", twice each, since sslmode=$sslMode tries each host again in the other TLS mode" else ""

// The timeouts the driver takes in whole seconds in an `Int`, from the least it can wait without reading 0 as no timeout at all.
private val wholeSecondTimeouts: ClosedRange<Duration> = 1.seconds..Int.MAX_VALUE.seconds

/** A connection URL's host count and query options, each option's name as given and its value decoded, as the driver reads them. */
internal class ConnectionUrl(val hosts: Int, val options: List<Pair<String, String>>) {

    private val valuesByName = options.toMap()

    /** The TLS mode the URL asks for, if it names one. */
    val sslMode: String? = valuesByName[PGProperty.SSL_MODE.getName()]

    /** How many response timeouts a silent host can spend: two when the TLS mode tries the host again in the other mode, from the same budget, and one otherwise. */
    val responseTimeoutsPerSilentHost: Int = if (sslMode in TLS_MODES_TRYING_TWICE) 2 else 1

    /** The names of the options given more than once. */
    fun repeatedOptions(): Set<String> = options.groupingBy { (name, _) -> name }.eachCount().filterValues { it > 1 }.keys

    /**
     * The driver properties the client sets beside the URL's options: the timeouts in [settings], the connect executor, and the server's detail line kept out of messages;
     * [applicationName] when the URL gives none, and no TLS when the URL asks for none, where the driver alone would try TLS first.
     */
    fun clientProperties(settings: PostgresConnectionSettings, applicationName: Name): Map<String, String> = buildMap {
        put(PGProperty.CONNECT_TIMEOUT.getName(), settings.connectionTimeout.inWholeSeconds.toString())
        put(PGProperty.SOCKET_TIMEOUT.getName(), settings.responseTimeout.inWholeSeconds.toString())
        put(PGProperty.LOGIN_TIMEOUT.getName(), settings.loginTimeout.inDriverSeconds())
        put(PGProperty.CONNECT_EXECUTOR.getName(), VirtualThreadConnectExecutor::class.java.name)
        put(PGProperty.LOG_SERVER_ERROR_DETAIL.getName(), false.toString())
        if (PGProperty.APPLICATION_NAME.getName() !in valuesByName) { put(PGProperty.APPLICATION_NAME.getName(), applicationName.value) }
        if (sslMode == null && valuesByName[PGProperty.SSL.getName()] != true.toString()) { put(PGProperty.SSL_MODE.getName(), NO_TLS) }
    }

    // The driver reads its login timeout as seconds with a fraction, so a whole number of milliseconds passes exactly.
    private fun Duration.inDriverSeconds() = "${inWholeMilliseconds / 1000}.${(inWholeMilliseconds % 1000).toString().padStart(3, '0')}"

    private companion object {
        val TLS_MODES_TRYING_TWICE = setOf("prefer", "allow")
        const val NO_TLS = "disable"
    }
}
