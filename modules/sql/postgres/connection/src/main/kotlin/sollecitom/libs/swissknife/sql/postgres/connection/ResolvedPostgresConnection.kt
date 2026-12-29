package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.ds.PGSimpleDataSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.durationsInWholeMilliseconds
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import java.net.URI
import javax.sql.DataSource
import kotlin.time.Duration

/**
 * A connection to Postgres whose URL options and timeouts have been checked: where and as whom it connects, named how in the server's sessions, and how long opening may take.
 * [PostgresConnectionConfiguration.resolve] makes one from an environment, and [of] from values in code; both refuse every problem at once.
 * It prints where it connects and its [settings], never its credentials or the URL's query, which may carry secrets.
 */
class ResolvedPostgresConnection internal constructor(private val options: SqlConnectionOptions, val settings: PostgresConnectionSettings, private val clientProperties: Map<String, String>) {

    /** Where the database is: every host and port, and the database, without the URL's user information or query, so it's safe to log. */
    val location: URI get() = options.location

    /**
     * A new data source opening connections as resolved, each opening bounded by [settings]; once a connection is open, each read on it waits as [networkTimeoutOnceOpen] says.
     * Its login timeout can't be changed: a pool would set it from how long one caller waits, while an opening serves the pool.
     * [pinnedProperties] are driver properties whoever uses the connection sets over the URL's, such as `logServerErrorDetail=false`.
     */
    fun dataSource(networkTimeoutOnceOpen: NetworkTimeoutOnceOpen, pinnedProperties: Map<String, String> = emptyMap()): DataSource {

        val driver = PGSimpleDataSource()
        driver.setURL("jdbc:postgresql:" + options.schemeLessURI.toString().substringAfter(':'))
        (clientProperties + pinnedProperties).forEach { (name, value) -> driver.setProperty(name, value) }
        driver.user = options.user.value
        driver.password = options.password.value
        return ResolvedConnectionDataSource(driver, networkTimeoutOnceOpen, settings.loginTimeout)
    }

    override fun toString() = "Postgres at $location, $settings"

    /** How long each read on an open connection waits for the server. */
    sealed interface NetworkTimeoutOnceOpen {

        /** As long as the server takes, as a long migration needs. */
        data object None : NetworkTimeoutOnceOpen

        /** Up to [timeout], after which the read fails and the connection with it. */
        class Bounded private constructor(val timeout: Duration) : NetworkTimeoutOnceOpen {

            override fun toString() = timeout.toString()

            companion object {

                /** Refuses a [timeout] outside `1ms` to `Int.MAX_VALUE` milliseconds, the range the driver takes. */
                fun of(timeout: Duration): Bounded {

                    require(timeout in durationsInWholeMilliseconds) { "a network timeout must be at least ${durationsInWholeMilliseconds.start} and at most ${durationsInWholeMilliseconds.endInclusive}, but was $timeout" }
                    return Bounded(timeout)
                }
            }
        }
    }

    companion object {

        /**
         * The connection at [options], whose opening is bounded by [settings], named [applicationName] in the server's sessions and logs unless the URL's `ApplicationName` names it.
         * [defaultSslMode] is the TLS mode when the URL asks for none, with no `sslmode`, and no `ssl` or `ssl=false`: whoever uses the connection decides it, as it decides [userRefusals], the URL options its own use overrides.
         * Refuses, naming every problem at once as a `ConfigurationRefused`, a URL query option that's refused, user information in the URL, and timeouts that contradict each other, each named as `<root>.…`.
         */
        fun of(options: SqlConnectionOptions, settings: PostgresConnectionSettings = PostgresConnectionSettings(), applicationName: Name, defaultSslMode: PostgresSslMode, userRefusals: UrlOptionRefusals = UrlOptionRefusals.none): ResolvedPostgresConnection {

            val problems = ConfigurationProblems()
            val resolved = problems.resolvedConnection(options, settings.connectionTimeout, settings.responseTimeout, settings.loginTimeout, applicationName, defaultSslMode, userRefusals, ConnectionSettingNames.documented())
            problems.reportAndRefuseIfAny()
            return resolved!!
        }
    }
}
