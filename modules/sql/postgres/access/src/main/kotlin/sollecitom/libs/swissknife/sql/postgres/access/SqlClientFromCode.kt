package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.extensions.concurrency.VirtualThreads
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import sollecitom.libs.swissknife.sql.postgres.connection.PostgresSslMode
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection

/**
 * A new client of the database at [options], within [settings], named [applicationName] in the server's sessions and logs unless the URL's `ApplicationName` names it, running its blocking calls on [dispatcher].
 * Checked as a configured client is, refusing every problem at once as a `ConfigurationRefused`, each setting named as `<root>.…`.
 */
fun SqlClient.Companion.of(options: SqlConnectionOptions, settings: SqlClientSettings = SqlClientSettings(), applicationName: Name, dispatcher: CoroutineDispatcher = Dispatchers.VirtualThreads): SqlClient {

    val names = ClientSettingNames.documented()
    val connection = ResolvedPostgresConnection.of(options, settings.connection, applicationName, defaultSslMode = PostgresSslMode.Disable, userRefusals = ClientUrlOptionRefusals(names))
    val problems = ConfigurationProblems()
    val checked = with(settings) {
        problems.checkedClientSettings(
            connection = connection.settings, poolMaximumSize = poolMaximumSize, poolMaximumSizeGiven = poolMaximumSize != null, poolInitialSize = poolInitialSize, poolMinimumIdle = poolMinimumIdle,
            poolAcquireTimeout = poolAcquireTimeout, poolIdleTimeout = poolIdleTimeout, poolMaximumLifetime = poolMaximumLifetime, statementTimeout = statementTimeout, transactionIdleTimeout = transactionIdleTimeout,
            socketTimeout = socketTimeout, socketTimeoutGiven = socketTimeout != null, fetchSize = fetchSize, names = names,
        )
    }
    problems.reportAndRefuseIfAny()
    return PooledSqlClient.of(connection, checked!!, applicationName, dispatcher)
}
