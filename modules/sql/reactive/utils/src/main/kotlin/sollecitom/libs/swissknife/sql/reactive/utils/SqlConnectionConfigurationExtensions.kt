package sollecitom.libs.swissknife.sql.reactive.utils

import io.r2dbc.spi.ConnectionFactoryOptions
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration

/**
 * A new client drawing connections from a pool, to the database configured in [environment] where this configuration says.
 * [customize] changes the connection options last, so what it sets wins over the environment; it can also set the pool's own options.
 */
fun SqlConnectionConfiguration.newClient(environment: Environment, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): DatabaseClient = options(environment).createPooledR2dbcClient(customize = customize)
