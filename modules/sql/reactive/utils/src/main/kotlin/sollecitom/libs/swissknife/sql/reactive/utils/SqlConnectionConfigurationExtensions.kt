package sollecitom.libs.swissknife.sql.reactive.utils

import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_ACQUIRE_TIME
import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_SIZE
import io.r2dbc.spi.ConnectionFactories
import io.r2dbc.spi.ConnectionFactoryOptions
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.sql.domain.SqlClientSettings
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import kotlin.time.toJavaDuration

/**
 * A new client drawing connections from a pool, to the database configured in [environment] where this configuration says, created from [newClientOptions].
 * [customize] changes the connection options last, so what it sets wins over the environment and the defaults; it can also set the pool's own options.
 */
fun SqlConnectionConfiguration.newClient(environment: Environment, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): DatabaseClient = newClientOptions(environment, customize).let(ConnectionFactories::get).let(DatabaseClient::create)

/**
 * The options [newClient] creates its pooled client from: the connection options and URL query options, the connection timeout and acquire timeout, each at its default unless the environment sets it, the pool's maximum size only when the environment or the URL sets it, then [customize].
 * The pool derives what nothing sets, such as its initial size, and its maximum size from that.
 */
fun SqlConnectionConfiguration.newClientOptions(environment: Environment, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): ConnectionFactoryOptions {

    val settings = clientSettings(environment)
    return settings.connectionOptions.asConnectionFactoryOptions(connectTimeout = settings.connectionTimeout).poolSettings(settings).apply(customize).build().pooled()
}

private fun ConnectionFactoryOptions.Builder.poolSettings(settings: SqlClientSettings): ConnectionFactoryOptions.Builder = apply {
    option(MAX_ACQUIRE_TIME, settings.poolAcquireTimeout.toJavaDuration())
    when (val maximumSize = settings.poolMaximumSize) {
        is SqlClientSettings.PoolMaximumSize.Configured -> option(MAX_SIZE, maximumSize.size)
        SqlClientSettings.PoolMaximumSize.DerivedByThePool -> Unit
    }
}
