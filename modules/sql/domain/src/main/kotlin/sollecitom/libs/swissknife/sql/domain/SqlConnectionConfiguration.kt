package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey

/** Where the options for connecting to a SQL database sit in the environment, under [root]. */
class SqlConnectionConfiguration(val root: String) {

    val url = EnvironmentKey.javaURI().required("$root.connection.url")
    val username = EnvironmentKey.name().required("$root.authentication.username")
    val password = EnvironmentKey.password().required("$root.authentication.password")

    /** The connection options set in [environment]. */
    fun options(environment: Environment) = SqlConnectionOptions(schemeLessURI = url(environment), user = username(environment), password = password(environment))

    companion object
}
