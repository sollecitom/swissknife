package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.PGProperty
import org.postgresql.util.PGPropertyUtil

/*
 * The URL query options refused for every user of a connection, each naming why. The driver reads every other option as it is, and checks it as it connects.
 * An option is refused only when it would break what resolving a connection promises: the timeout model, the TLS mode it's checked against, opening on virtual threads,
 * and the hosts and database the URL names, which the timeout model counts and logs show. Whoever uses the connection refuses what its own use overrides, in its own words.
 */
internal class RefusedUrlOptions(names: ConnectionSettingNames) {

    /** Why the URL query option called [name] is refused, or nothing if the driver reads it as it is. */
    fun reasonFor(name: String): String? = reasons[name] ?: REDIRECTS.takeIf { PGPropertyUtil.translatePGServiceToPGProperty(name) != name }

    /** The names refused as they're spelt here; the driver reads `host`, `port` and `dbname` as the host, port and database however they're spelt, and those are refused too. */
    val refusedNames: Set<String> get() = reasons.keys

    private val reasons: Map<String, String> = mapOf(
        PGProperty.CONNECT_TIMEOUT to "is set from '${names.connectionTimeout}': set that instead, a duration in whole seconds, such as 5s",
        PGProperty.SOCKET_TIMEOUT to "is set from '${names.responseTimeout}' while a connection opens: set that instead; what bounds reads once it's open is up to whoever uses the connection",
        PGProperty.LOGIN_TIMEOUT to "is set from '${names.loginTimeout}': set that instead, a duration, such as 15s",
        PGProperty.CONNECT_EXECUTOR to OPENS_ON_VIRTUAL_THREADS,
        PGProperty.CONNECT_EXECUTOR_ARG to OPENS_ON_VIRTUAL_THREADS,
        PGProperty.PG_HOST to REDIRECTS,
        PGProperty.PG_PORT to REDIRECTS,
        PGProperty.PG_DBNAME to REDIRECTS,
        PGProperty.SERVICE to "loads options from a service file, which could set the TLS mode or timeouts past the checks made here: set them in the URL instead",
    ).mapKeys { (option, _) -> option.getName() }

    private companion object {
        // The driver reads the URL's query after its hosts and path, so these would override them.
        const val REDIRECTS = "would connect somewhere other than the hosts and database the URL names, which the connection timeouts are checked against and logs show"
        const val OPENS_ON_VIRTUAL_THREADS = "is set when the connection is resolved, so connections open on virtual threads, never leaving a platform thread blocked on a silent server"
    }
}
