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

    /** The name of the URL's query option [option]. */
    fun urlOption(option: String) = "$url?$option"

    companion object {

        /** The names a connection resolved without an environment uses, under `<root>`, as the documentation writes them. */
        fun documented() = ConnectionSettingNames(PostgresConnectionConfiguration(root = "<root>"))
    }
}
