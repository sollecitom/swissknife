package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolInitialSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumLifetime
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.SocketTimeout
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.TransactionIdleTimeout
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
    poolMaximumSize: PoolMaximumSize?, poolInitialSize: PoolInitialSize?, poolMinimumIdle: Int?, poolAcquireTimeout: Duration?, poolIdleTimeout: Duration?, poolMaximumLifetime: PoolMaximumLifetime?,
    statementTimeout: Duration?, transactionIdleTimeout: TransactionIdleTimeout?, socketTimeout: SocketTimeout?, fetchSize: Int?,
    names: ClientSettingNames,
): SqlClientSettings? {

    val maximum = poolMaximumSize?.let { if (it is PoolMaximumSize.Configured) atLeast(it.size, 1, names.poolMaximumSize)?.let { _ -> it } else it }
    val initial = poolInitialSize?.let { if (it is PoolInitialSize.Configured) atLeast(it.size, 0, names.poolInitialSize)?.let { _ -> it } else it }
    val minimumIdle = poolMinimumIdle?.let { atLeast(it, 0, names.poolMinimumIdle) }
    val acquire = poolAcquireTimeout?.let { within(it, ANY_MILLISECONDS, names.poolAcquireTimeout) }
    val idle = poolIdleTimeout?.let { within(it, MIN_IDLE_TIMEOUT..MAX_MILLISECONDS, names.poolIdleTimeout, why = ", since the pool resets shorter ones") }
    val lifetime = poolMaximumLifetime?.let { if (it is PoolMaximumLifetime.Limited) within(it.duration, MIN_LIFETIME..MAX_MILLISECONDS, names.poolMaximumLifetime, why = ", or unlimited, since the pool resets shorter ones")?.let { _ -> it } else it }
    val statement = statementTimeout?.let { within(it, ANY_MILLISECONDS, names.statementTimeout) }
    val transactionIdle = transactionIdleTimeout?.let { if (it is TransactionIdleTimeout.Limited) within(it.duration, ANY_MILLISECONDS, names.transactionIdleTimeout, why = ", or off")?.let { _ -> it } else it }
    val socket = socketTimeout?.let { if (it is SocketTimeout.Configured) within(it.duration, ANY_MILLISECONDS, names.socketTimeout)?.let { _ -> it } else it }
    val fetch = fetchSize?.let { atLeast(it, 1, names.fetchSize) }
    if (listOf(maximum, initial, minimumIdle, acquire, idle, lifetime, statement, transactionIdle, socket, fetch, connection).any { it == null }) return null

    val settings = SqlClientSettings(connection!!, maximum!!, initial!!, minimumIdle!!, acquire!!, idle!!, lifetime!!, statement!!, transactionIdle!!, socket!!, fetch!!)
    val problems = listOfNotNull(
        OutOfRange(setting = names.poolInitialSize, value = "$initial", accepts = "at most '${names.poolMaximumSize}', $maximum").takeIf { initial is PoolInitialSize.Configured && maximum is PoolMaximumSize.Configured && initial.size > maximum.size },
        OutOfRange(setting = names.poolMinimumIdle, value = "$minimumIdle", accepts = "at most the pool's maximum size, ${settings.effectivePoolMaximumSize}").takeIf { minimumIdle > settings.effectivePoolMaximumSize },
        socketTimeoutProblem(settings, names),
    )
    problems.forEach(::add)
    return settings.takeIf { problems.isEmpty() }
}

// Each read on an open connection must outlast the statement it waits for, or a statement the server would still allow fails as a broken connection.
private fun socketTimeoutProblem(settings: SqlClientSettings, names: ClientSettingNames): OutOfRange? {

    val socket = settings.effectiveSocketTimeout
    return when (settings.socketTimeout) {
        is SocketTimeout.Configured -> OutOfRange(setting = names.socketTimeout, value = "$socket", accepts = "more than '${names.statementTimeout}', ${settings.statementTimeout}").takeIf { socket <= settings.statementTimeout }
        SocketTimeout.Derived -> OutOfRange(setting = names.statementTimeout, value = "${settings.statementTimeout}", accepts = "at most ${MAX_MILLISECONDS - SqlClientSettings.SOCKET_TIMEOUT_MARGIN}, so the socket timeout derived from it, ${SqlClientSettings.SOCKET_TIMEOUT_MARGIN} more, fits; or set '${names.socketTimeout}'").takeIf { socket > MAX_MILLISECONDS }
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
 * The URL options the client refuses beside those refused for every user: each would break one of the client's own promises, or be overridden by its settings, its pool or the statements it runs on each new connection.
 * Every other option tunes the driver, and passes through.
 */
internal class ClientUrlOptionRefusals(private val names: ClientSettingNames) : UrlOptionRefusals {

    override fun reasonFor(name: String, value: String): String? = when (name) {
        "logServerErrorDetail" -> "is set to false by the client, so the server's detail line, which can carry row values, stays out of exception messages".takeUnless { value.equals("false", ignoreCase = true) }
        "readOnly" -> "is overridden by the client's pool, which marks each connection it lends read-write: use a transaction definition with read-only access instead".takeIf { value.equals("true", ignoreCase = true) }
        "autosave" -> "would roll a failed statement back to a savepoint, so its transaction would commit instead of failing".takeUnless { value.equals("never", ignoreCase = true) }
        "preferQueryMode" -> "would stop the driver using server-side cursors, so a stream would read every row at once".takeIf { value.equals("simple", ignoreCase = true) }
        "reWriteBatchedInserts" -> "would make a batch return no update counts, which updateEach hands back".takeIf { value.equals("true", ignoreCase = true) }
        "maxSize" -> "was the R2DBC pool's option, which this client doesn't read: set '${names.poolMaximumSize}' instead"
        "maxAcquireTime" -> "was the R2DBC pool's option, which this client doesn't read: set '${names.poolAcquireTimeout}' instead"
        "defaultRowFetchSize" -> "is overridden by the client, which sets each stream's fetch size: set '${names.fetchSize}' instead"
        "cancelSignalTimeout" -> "of 0 would let a cancelled call wait for ever for the server to take its cancel".takeIf { value.trim().toDoubleOrNull() == 0.0 }
        "options" -> serverSettingsSetOnEachConnection(value).takeIf { it.isNotEmpty() }?.joinToString(separator = "; ")
        else -> null
    }

    // The settings the client sets on each new connection, overriding the URL's: the server reads `-c name=value` and `--name=value`, in any case, with dashes for underscores.
    private fun serverSettingsSetOnEachConnection(value: String): List<String> = SERVER_SETTING.findAll(value).map { it.groupValues[1] }.mapNotNull { setting ->
        when (setting.lowercase().replace('-', '_')) {
            "statement_timeout" -> "the server setting $setting is the client's to set on each new connection: set '${names.statementTimeout}' instead"
            "idle_in_transaction_session_timeout" -> "the server setting $setting is the client's to set on each new connection: set '${names.transactionIdleTimeout}' instead"
            else -> null
        }
    }.toList()

    private companion object {
        val SERVER_SETTING = Regex("""(?:-c\s*|--)([A-Za-z_][A-Za-z0-9_.-]*)=""")
    }
}
