package sollecitom.libs.swissknife.sql.postgres.connection

/*
 * What the problems found resolving a connection call each setting they name: its key under the configuration's root.
 * A connection resolved without an environment names them under `<root>`, as the documentation does.
 */
internal class ConnectionSettingNames(configuration: PostgresConnectionConfiguration) {

    val url = configuration.connection.url.name
    val username = configuration.connection.username.name
    val password = configuration.connection.password.name
    val connectionTimeout = configuration.connection.connectionTimeout.name
    val responseTimeout = configuration.responseTimeout.name
    val loginTimeout = configuration.loginTimeout.name
    val poolMaximumSize = configuration.connection.poolMaximumSize.name
    val poolAcquireTimeout = configuration.connection.poolAcquireTimeout.name
    // The client's own keys, which refusals point to: sql-postgres-access declares them, and it builds on this module, so they can't be referred to here.
    val poolInitialSize = "${configuration.root}.pool.initial.size"
    val poolMinimumIdle = "${configuration.root}.pool.minimum.idle"
    val poolIdleTimeout = "${configuration.root}.pool.idle.timeout"
    val poolMaximumLifetime = "${configuration.root}.pool.maximum.lifetime"
    val statementTimeout = "${configuration.root}.statement.timeout"
    val transactionIdleTimeout = "${configuration.root}.transaction.idle.timeout"
    val fetchSize = "${configuration.root}.fetch.size"

    /** The name of the URL's query option [option]. */
    fun urlOption(option: String) = "$url?$option"

    companion object {

        /** The names a connection resolved without an environment uses, under `<root>`, as the documentation writes them. */
        fun documented() = ConnectionSettingNames(PostgresConnectionConfiguration(root = "<root>"))
    }
}
