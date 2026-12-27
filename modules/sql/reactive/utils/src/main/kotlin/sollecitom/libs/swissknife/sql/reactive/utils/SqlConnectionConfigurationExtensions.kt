package sollecitom.libs.swissknife.sql.reactive.utils

import io.r2dbc.pool.PoolingConnectionFactoryProvider.INITIAL_SIZE
import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_ACQUIRE_TIME
import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_IDLE_TIME
import io.r2dbc.pool.PoolingConnectionFactoryProvider.MAX_SIZE
import io.r2dbc.spi.ConnectionFactoryOptions
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.sql.domain.SqlClientSettings
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import kotlin.time.toJavaDuration

/**
 * A new client drawing connections from a pool, to the database configured in [environment] where this configuration says, with its connection and pool settings, each at its default unless the environment sets it.
 * [customize] changes the connection options last, so what it sets wins over the environment and the defaults; it can also set the pool's own options.
 */
fun SqlConnectionConfiguration.newClient(environment: Environment, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): DatabaseClient {

    val settings = clientSettings(environment)
    return settings.connectionOptions.createPooledR2dbcClient(connectTimeout = settings.connectionTimeout) { poolSettings(settings).customize() }
}

private fun ConnectionFactoryOptions.Builder.poolSettings(settings: SqlClientSettings): ConnectionFactoryOptions.Builder = option(INITIAL_SIZE, settings.poolInitialSize)
    .option(MAX_SIZE, settings.poolMaximumSize)
    .option(MAX_ACQUIRE_TIME, settings.poolAcquireTimeout.toJavaDuration())
    .option(MAX_IDLE_TIME, settings.poolMaximumIdleTime.toJavaDuration())
