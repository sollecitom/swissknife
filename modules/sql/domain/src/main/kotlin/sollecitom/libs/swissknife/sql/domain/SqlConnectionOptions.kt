package sollecitom.libs.swissknife.sql.domain

import sollecitom.libs.swissknife.core.domain.security.Password
import sollecitom.libs.swissknife.core.domain.text.Name
import java.net.URI

/** Database connection options with a scheme-less URI that can be prefixed with JDBC or R2DBC schemes. */
data class SqlConnectionOptions(val schemeLessURI: URI, val user: Name, val password: Password) {

    val r2dbcURI = uriWithScheme(R2DBC)
    val jdbcURI = uriWithScheme(JDBC)

    /** Where the database is (scheme, every host and port, and path), without the query or user info, which can carry secrets such as `password` or `sslpassword`; safe to log. */
    val location: URI = URI.create("${schemeLessURI.scheme}://${schemeLessURI.rawAuthority.orEmpty().substringAfterLast('@')}${schemeLessURI.rawPath.orEmpty()}")

    /** Prepends the given [scheme] (e.g., "jdbc" or "r2dbc") to the base URI. */
    fun uriWithScheme(scheme: String): URI = "${scheme}:${schemeLessURI}".let(URI::create)

    override fun toString() = "SqlConnectionOptions(location=$location, user=$user, password=$password)"

    companion object {
        private const val JDBC = "jdbc"
        private const val R2DBC = "r2dbc"
    }
}