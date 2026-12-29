package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresConnectionSettings
import sollecitom.libs.swissknife.sql.postgres.connection.UrlOptionRefusals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * Checks the client's settings, each alone and then against the others, recording each problem: one function for a client configured in an environment and one made in code.
 * A setting is nothing when reading it already failed, recording why; the checks that need it are skipped. The pool's floors are refused here, where the pool would reset them silently.
 */
internal fun ConfigurationProblems.checkedClientSettings(
    connection: PostgresConnectionSettings?,
    poolMaximumSize: Int?, poolMaximumSizeGiven: Boolean, poolInitialSize: Int?, poolMinimumIdle: Int?, poolAcquireTimeout: Duration?, poolIdleTimeout: Duration?, poolMaximumLifetime: Duration?,
    statementTimeout: Duration?, transactionIdleTimeout: Duration?, socketTimeout: Duration?, socketTimeoutGiven: Boolean, fetchSize: Int?,
    names: ClientSettingNames,
): SqlClientSettings? {

    val maximum = if (poolMaximumSizeGiven) poolMaximumSize?.let { atLeast(it, 1, names.poolMaximumSize) } else null
    val initial = poolInitialSize?.let { atLeast(it, 0, names.poolInitialSize) }
    val minimumIdle = poolMinimumIdle?.let { atLeast(it, 0, names.poolMinimumIdle) }
    val acquire = poolAcquireTimeout?.let { within(it, ANY_MILLISECONDS, names.poolAcquireTimeout) }
    val idle = poolIdleTimeout?.let { within(it, MIN_IDLE_TIMEOUT..MAX_MILLISECONDS, names.poolIdleTimeout, why = ", since the pool resets shorter ones") }
    val lifetime = poolMaximumLifetime?.let { if (it.isInfinite()) it else within(it, MIN_LIFETIME..MAX_MILLISECONDS, names.poolMaximumLifetime, why = ", or unlimited, since the pool resets shorter ones") }
    val statement = statementTimeout?.let { within(it, ANY_MILLISECONDS, names.statementTimeout) }
    val transactionIdle = transactionIdleTimeout?.let { if (it.isInfinite()) it else within(it, ANY_MILLISECONDS, names.transactionIdleTimeout, why = ", or off") }
    val socket = if (socketTimeoutGiven) socketTimeout?.let { within(it, ANY_MILLISECONDS, names.socketTimeout) } else null
    val fetch = fetchSize?.let { atLeast(it, 1, names.fetchSize) }
    val failedAlone = listOf(acquire, idle, lifetime, statement, transactionIdle, fetch, initial, minimumIdle, connection).any { it == null } || (poolMaximumSizeGiven && maximum == null) || (socketTimeoutGiven && socket == null)
    if (failedAlone) return null

    val settings = SqlClientSettings(connection!!, maximum, initial!!, minimumIdle!!, acquire!!, idle!!, lifetime!!, statement!!, transactionIdle!!, socket, fetch!!)
    val problems = listOfNotNull(
        OutOfRange(setting = names.poolInitialSize, value = initial.toString(), accepts = "at most '${names.poolMaximumSize}', $maximum").takeIf { maximum != null && initial > maximum },
        OutOfRange(setting = names.poolMinimumIdle, value = minimumIdle.toString(), accepts = "at most the pool's maximum size, ${settings.effectivePoolMaximumSize}").takeIf { minimumIdle > settings.effectivePoolMaximumSize },
        socketTimeoutProblem(settings, names),
    )
    problems.forEach(::add)
    return settings.takeIf { problems.isEmpty() }
}

// Each read on an open connection must outlast the statement it waits for, or a statement the server would still allow fails as a broken connection.
private fun socketTimeoutProblem(settings: SqlClientSettings, names: ClientSettingNames): OutOfRange? {

    val socket = settings.effectiveSocketTimeout
    return when {
        settings.socketTimeout != null && socket <= settings.statementTimeout -> OutOfRange(setting = names.socketTimeout, value = socket.toString(), accepts = "more than '${names.statementTimeout}', ${settings.statementTimeout}")
        settings.socketTimeout == null && socket > MAX_MILLISECONDS -> OutOfRange(setting = names.statementTimeout, value = settings.statementTimeout.toString(), accepts = "at most ${MAX_MILLISECONDS - SqlClientSettings.SOCKET_TIMEOUT_MARGIN}, so the socket timeout derived from it, ${SqlClientSettings.SOCKET_TIMEOUT_MARGIN} more, fits; or set '${names.socketTimeout}'")
        else -> null
    }
}

private fun ConfigurationProblems.atLeast(value: Int, minimum: Int, setting: String): Int? = if (value >= minimum) value else null.also { add(OutOfRange(setting = setting, value = value.toString(), accepts = "at least $minimum")) }

private fun ConfigurationProblems.within(value: Duration, range: ClosedRange<Duration>, setting: String, why: String = ""): Duration? = when {
    value in range && value == value.inWholeMilliseconds.milliseconds -> value
    else -> null.also { add(OutOfRange(setting = setting, value = value.toString(), accepts = "a whole number of milliseconds, at least ${range.start} and at most ${range.endInclusive}$why")) }
}

private val MAX_MILLISECONDS = Int.MAX_VALUE.milliseconds
private val ANY_MILLISECONDS = 1.milliseconds..MAX_MILLISECONDS
private val MIN_IDLE_TIMEOUT = 10.seconds
private val MIN_LIFETIME = 30.seconds

/*
 * The URL options the client refuses beside those refused for every user: each would break one of the client's own promises, or be overridden by its pool or the statements it runs on each new connection.
 * Every other option tunes the driver, and passes through.
 */
internal class ClientUrlOptionRefusals(private val names: ClientSettingNames) : UrlOptionRefusals {

    override fun reasonFor(name: String, value: String): String? = when (name) {
        "logServerErrorDetail" -> "is set to false by the client, so the server's detail line, which can carry row values, stays out of exception messages".takeUnless { value.equals("false", ignoreCase = true) }
        "readOnly" -> "is overridden by the client's pool, which marks each connection it lends read-write: use a transaction definition with read-only access instead".takeIf { value.equals("true", ignoreCase = true) }
        "autosave" -> "would roll a failed statement back to a savepoint, so its transaction would commit instead of failing".takeUnless { value.equals("never", ignoreCase = true) }
        "preferQueryMode" -> "would stop the driver using server-side cursors, so a stream would read every row at once".takeIf { value.equals("simple", ignoreCase = true) }
        "reWriteBatchedInserts" -> "would make a batch return no update counts, which updateEach hands back".takeIf { value.equals("true", ignoreCase = true) }
        "options" -> serverSettingsSetOnEachConnection(value).takeIf { it.isNotEmpty() }?.joinToString(separator = "; ")
        else -> null
    }

    // The settings the client sets on each new connection, overriding the URL's: the server reads `-c name=value` and `--name=value`, in any case, with dashes for underscores.
    private fun serverSettingsSetOnEachConnection(value: String): List<String> = SERVER_SETTING.findAll(value).map { it.groupValues[1] }.mapNotNull { setting ->
        when (setting.lowercase().replace('-', '_')) {
            "statement_timeout" -> "the server setting $setting is set by the client on each new connection: set '${names.statementTimeout}' instead"
            "idle_in_transaction_session_timeout" -> "the server setting $setting is set by the client on each new connection: set '${names.transactionIdleTimeout}' instead"
            else -> null
        }
    }.toList()

    private companion object {
        val SERVER_SETTING = Regex("""(?:-c\s*|--)([A-Za-z_][A-Za-z0-9_.-]*)=""")
    }
}
