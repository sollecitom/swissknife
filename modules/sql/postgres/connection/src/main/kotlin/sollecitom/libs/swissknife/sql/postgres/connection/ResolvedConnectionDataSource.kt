package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.ds.PGSimpleDataSource
import sollecitom.libs.swissknife.sql.postgres.connection.ResolvedPostgresConnection.NetworkTimeoutOnceOpen
import java.io.PrintWriter
import java.sql.Connection
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.concurrent.Executor
import java.util.logging.Logger
import javax.sql.DataSource
import kotlin.time.Duration

/*
 * The driver's data source with the client's properties, setting each connection's network timeout as it opens, from what bounded its opening to what its user wants once it's open.
 * Its login timeout stays as resolved: setting one does nothing, since a pool would set it from how long one caller waits.
 */
internal class ResolvedConnectionDataSource(private val driver: PGSimpleDataSource, private val networkTimeoutOnceOpen: NetworkTimeoutOnceOpen, private val loginTimeout: Duration) : DataSource {

    override fun getConnection(): Connection = driver.connection.withNetworkTimeoutOnceOpen()

    override fun getConnection(username: String?, password: String?): Connection = driver.getConnection(username, password).withNetworkTimeoutOnceOpen()

    override fun setLoginTimeout(seconds: Int) {}

    // The resolved login timeout, rounded up to the whole seconds this API counts in.
    override fun getLoginTimeout(): Int = ((loginTimeout.inWholeMilliseconds + 999) / 1000).toInt()

    override fun getLogWriter(): PrintWriter? = driver.logWriter

    override fun setLogWriter(out: PrintWriter?) {

        driver.logWriter = out
    }

    override fun getParentLogger(): Logger = driver.parentLogger

    // Unwrapping would hand out the driver's data source, whose login timeout can be changed.
    override fun <T> unwrap(iface: Class<T>): T = if (iface.isInstance(this)) iface.cast(this) else throw SQLFeatureNotSupportedException("a resolved connection's data source wraps nothing it hands out")

    override fun isWrapperFor(iface: Class<*>): Boolean = iface.isInstance(this)

    // A connection whose timeout can't be set is closed, never handed out still bounded by the opening's response timeout.
    private fun Connection.withNetworkTimeoutOnceOpen(): Connection = try {
        setNetworkTimeout(UNUSED_BY_THE_DRIVER, networkTimeoutOnceOpen.inWholeMilliseconds())
        this
    } catch (failure: SQLException) {
        closeAfter(failure)
        throw failure
    }

    private fun Connection.closeAfter(failure: SQLException) {

        try {
            close()
        } catch (closing: SQLException) {
            failure.addSuppressed(closing)
        }
    }

    private fun NetworkTimeoutOnceOpen.inWholeMilliseconds(): Int = when (this) {
        NetworkTimeoutOnceOpen.None -> NO_TIMEOUT
        is NetworkTimeoutOnceOpen.Bounded -> timeout.inWholeMilliseconds.toInt()
    }

    private companion object {
        // The driver's network timeout for waiting as long as the server takes.
        const val NO_TIMEOUT = 0
        // The driver applies the timeout on the calling thread, never through the executor the API asks for.
        val UNUSED_BY_THE_DRIVER = Executor { it.run() }
    }
}
