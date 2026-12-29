package sollecitom.libs.swissknife.sql.postgres.utils

import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import io.r2dbc.postgresql.codec.Json
import kotlinx.coroutines.reactive.awaitSingle
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import sollecitom.libs.swissknife.core.domain.lifecycle.LifecycleManager
import sollecitom.libs.swissknife.core.domain.lifecycle.standard
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.sql.reactive.utils.WithSqlConnectivity
import sollecitom.libs.swissknife.sql.reactive.utils.createPooledR2dbcClient
import sollecitom.libs.swissknife.sql.reactive.utils.newTransactionManager
import sollecitom.libs.swissknife.sql.reactive.utils.nullOf
import sollecitom.libs.swissknife.sql.reactive.utils.shutdown
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.time.Instant
import java.util.UUID

/*
 * What the R2DBC client does today where the JDBC client that replaces it must decide to match it or flag the difference.
 * The JDBC client's tests state the same scenarios, and these go with the R2DBC client.
 */
@TestInstance(PER_CLASS)
class R2dbcClientBehaviourTests : WithSqlConnectivity.Transactional, LifecycleManager by LifecycleManager.standard {

    private val postgres = newPostgresContainer().apply { start() }
    override val sqlClient = postgres.connectionOptions().createPooledR2dbcClient()
    override val transactionManager = sqlClient.newTransactionManager()

    @Test
    fun `binding typed nulls into jsonb, uuid and timestamptz columns`() = test {

        "CREATE TABLE typed_nulls (id INT PRIMARY KEY, document JSONB, reference UUID, happened_at TIMESTAMPTZ)".execute().fetch().rowsUpdated().awaitSingle()

        val written = "INSERT INTO typed_nulls VALUES (:id, :document, :reference, :happenedAt)".execute("id" to 1, "document" to nullOf<Json>(), "reference" to nullOf<UUID>(), "happenedAt" to nullOf<Instant>()).fetch().rowsUpdated().awaitSingle()
        val allNull = "SELECT document IS NULL AND reference IS NULL AND happened_at IS NULL AS all_null FROM typed_nulls WHERE id = 1".execute().map { row -> row.get("all_null", Boolean::class.javaObjectType)!! }.one().awaitSingle()

        assertThat(written).isEqualTo(1L)
        assertThat(allNull).isTrue()
    }

    @Test
    fun `committing a transaction after one of its statements failed`() = test {

        "CREATE TABLE committed_after_a_failure (id INT PRIMARY KEY)".execute().fetch().rowsUpdated().awaitSingle()

        var failedStatement: Throwable? = null

        val outcome = runCatching {
            inTransaction {
                "INSERT INTO committed_after_a_failure VALUES (1)".execute().fetch().rowsUpdated().awaitSingle()
                failedStatement = runCatching { "INSERT INTO committed_after_a_failure VALUES (1)".execute().fetch().rowsUpdated().awaitSingle() }.exceptionOrNull()
                true
            }
        }
        val rows = "SELECT COUNT(*) AS rows FROM committed_after_a_failure".execute().map { row -> row.get("rows", Long::class.javaObjectType)!! }.one().awaitSingle()

        assertThat(failedStatement).isNotNull().isInstanceOf<DataIntegrityViolationException>()
        assertThat(outcome).failedThrowing<PessimisticLockingFailureException>().messageContains("ROLLBACK")
        assertThat(rows).isEqualTo(0L)
    }

    @Test
    fun `breaking a unique constraint`() = test {

        "CREATE TABLE accounts (holder TEXT PRIMARY KEY)".execute().fetch().rowsUpdated().awaitSingle()
        "INSERT INTO accounts VALUES (:holder)".execute("holder" to ROW_VALUE).fetch().rowsUpdated().awaitSingle()

        val attempt = runCatching { "INSERT INTO accounts VALUES (:holder)".execute("holder" to ROW_VALUE).fetch().rowsUpdated().awaitSingle() }

        val failure = assertThat(attempt).failedThrowing<DataIntegrityViolationException>()
        failure.messageContains("duplicate key")
        failure.transform { it.causes().joinToString { cause -> cause.message.orEmpty() } }.doesNotContain(ROW_VALUE)
    }

    @AfterAll
    fun stopEverything() = test {

        stopAll { sqlClient.shutdown() }
        postgres.stop()
    }

    private fun Throwable.causes(): List<Throwable> = generateSequence(this) { it.cause }.toList()

    private companion object {
        // A value a row holds, which only the server's detail line names.
        const val ROW_VALUE = "holder-named-only-in-the-detail"
    }
}
