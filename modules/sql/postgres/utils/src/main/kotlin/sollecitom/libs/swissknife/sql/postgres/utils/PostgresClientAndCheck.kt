package sollecitom.libs.swissknife.sql.postgres.utils

import org.springframework.r2dbc.core.DatabaseClient
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck

/** This client paired with a readiness check querying the Postgres database through it. */
fun DatabaseClient.withReadinessCheck(): ClientAndCheck<DatabaseClient> = ClientAndCheck(this, PostgresReadinessCheck(this))
