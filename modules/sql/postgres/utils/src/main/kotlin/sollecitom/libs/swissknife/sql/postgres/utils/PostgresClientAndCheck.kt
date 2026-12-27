package sollecitom.libs.swissknife.sql.postgres.utils

import io.r2dbc.spi.ConnectionFactoryOptions
import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.sql.domain.SqlConnectionConfiguration
import sollecitom.libs.swissknife.sql.reactive.utils.createPooledR2dbcClient

/**
 * A pooled client of the Postgres database configured in [environment] under [configurationRoot], as [SqlConnectionConfiguration] describes, paired with its readiness check.
 * [customize] changes the connection options last, so what it sets wins over the environment; it can also set the pool's own options.
 */
fun ClientAndCheck.Companion.postgresClient(environment: Environment, configurationRoot: String, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): ClientAndCheck<DatabaseClient> {

    val client = SqlConnectionConfiguration(configurationRoot).options(environment).createPooledR2dbcClient(customize = customize)
    return ClientAndCheck(client, PostgresReadinessCheck(client))
}
