package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.single
import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownScope
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult

/** A readiness check that runs `SELECT 1` through [client], named [adapterName] in its result. */
class PostgresReadinessCheck(private val client: SqlClient, private val adapterName: Name = defaultAdapterName) : ReadinessAware {

    override val readinessCheckName get() = adapterName

    override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult get() = { tryToQueryPostgres() }

    private suspend fun tryToQueryPostgres(): ReadinessCheckResult {

        logger.debug { "Attempting to connect to '${adapterName.value}' as part of a readiness check." }
        val attempt = suspendCatchingFailures { client.query(VALIDATION_QUERY, emptyList(), RowLimit.of(1)) { }.single() }.exceptionsOnly()
        val failure = attempt.exceptionOrNull() ?: return ReadinessCheckResult.Passed.also { logger.debug { "Successfully connected to '${adapterName.value}' as part of a readiness check." } }
        logger.debug(failure) { "Failed to connect to ${adapterName.value}" }
        return ReadinessCheckResult.Failed("failed to connect to '${adapterName.value}' as part of a readiness check")
    }

    companion object : Loggable() {
        private val defaultAdapterName = "Postgres".let(::Name)
        private const val VALIDATION_QUERY = "SELECT 1"
    }
}

/** This client paired with a readiness check querying the database through it. */
fun SqlClient.withReadinessCheck(): ClientAndCheck<SqlClient> = ClientAndCheck(this, PostgresReadinessCheck(this))

/** Closes this client's pool as a step of the shutdown in progress, logging under the name of [SqlClient]. */
context(shutdown: ShutdownScope)
suspend fun SqlClient.shutdown() = shutdown.stopping(this, namedAfter = SqlClient::class) { close() }

/** Closes the paired client's pool, as [SqlClient.shutdown] does. */
context(shutdown: ShutdownScope)
suspend fun ClientAndCheck<SqlClient>.shutdown() = value.shutdown()
