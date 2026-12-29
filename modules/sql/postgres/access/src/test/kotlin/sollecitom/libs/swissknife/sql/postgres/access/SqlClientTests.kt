package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.messageContains
import assertk.assertions.prop
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import org.junit.jupiter.api.AfterAll
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.postgresql.util.PSQLException
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@TestInstance(PER_CLASS)
class SqlClientTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val client = postgres.newSqlClient(Name("sql-client-tests"))
    private val names = AtomicInteger()

    @Test
    fun `writing and reading rows, with named and positional parameters`() = test {

        val table = name("accounts")
        client.update("CREATE TABLE $table (id BIGINT PRIMARY KEY, holder TEXT NOT NULL)")
        val written = client.updateEach("INSERT INTO $table VALUES (:id, :holder)", listOf(listOf("id" to 1L, "holder" to "ada"), listOf("id" to 2L, "holder" to "bob")))

        val holders = client.query("SELECT holder FROM $table WHERE id >= \$1 ORDER BY id", listOf("\$1" to 1L), RowLimit.of(10)) { it.getValue<String>("holder") }.toList()

        assertThat(written).containsExactly(1L, 1L)
        assertThat(holders).containsExactly("ada", "bob")
    }

    // The scenarios R2dbcClientBehaviourTests pinned on the client this one replaces.
    @Test
    fun `binding typed nulls into jsonb, uuid and timestamptz columns`() = test {

        val table = name("typed_nulls")
        client.update("CREATE TABLE $table (id INT PRIMARY KEY, document JSONB, reference UUID, happened_at TIMESTAMPTZ)")

        val written = client.update("INSERT INTO $table VALUES (:id, :document, :reference, :happenedAt)", listOf("id" to 1, "document" to nullOf<SqlJson>(), "reference" to nullOf<UUID>(), "happenedAt" to nullOf<java.time.Instant>()))
        val nulls = client.query("SELECT num_nulls(document, reference, happened_at) AS n FROM $table", emptyList(), RowLimit.of(1)) { it.getValue<Int>("n") }.single()

        assertThat(written).isEqualTo(1L)
        assertThat(nulls).isEqualTo(3)
    }

    @Test
    fun `breaking a unique constraint`() = test {

        val table = name("holders")
        client.update("CREATE TABLE $table (holder TEXT PRIMARY KEY)")
        client.update("INSERT INTO $table VALUES (:holder)", listOf("holder" to ROW_VALUE))

        val attempt = suspendCatchingFailures { client.update("INSERT INTO $table VALUES (:holder)", listOf("holder" to ROW_VALUE)) }

        val failure = assertThat(attempt).failedThrowing<PSQLException>()
        failure.messageContains("duplicate key")
        failure.transform { it.message.orEmpty() }.doesNotContain(ROW_VALUE)
        failure.transform { it.serverErrorMessage?.detail.orEmpty() }.contains(ROW_VALUE)
    }

    @Test
    fun `reading values at the types asked for`() = test {

        val values = client.query("SELECT 7::int4 AS small, '{\"a\": 1}'::jsonb AS document, TIMESTAMPTZ '2026-01-02T03:04:05Z' AS happened_at, NULL::text AS nothing", emptyList(), RowLimit.of(1)) { row ->
            listOf(row.getValue<Long>("small"), row.getValue<String>("document"), row.getValue<kotlin.time.Instant>("happened_at"), row.getValue<java.time.Instant>("happened_at"), row.getValueOrNull<String>("nothing"))
        }.single()

        assertThat(values).containsExactly(7L, "{\"a\": 1}", kotlin.time.Instant.parse("2026-01-02T03:04:05Z"), java.time.Instant.parse("2026-01-02T03:04:05Z"), null)
    }

    @Test
    fun `writing JSON and instants, and reading them back`() = test {

        val instant = kotlin.time.Instant.parse("2026-05-06T07:08:09.123456Z")

        val read = client.query("SELECT :document::text AS document, :happenedAt AS happened_at", listOf("document" to SqlJson("{\"b\": 2}"), "happenedAt" to instant), RowLimit.of(1)) { row -> row.getValue<String>("document") to row.getValue<kotlin.time.Instant>("happened_at") }.single()

        assertThat(read).isEqualTo("{\"b\": 2}" to instant)
    }

    @Test
    fun `attempting to read a whole number at a width it doesn't fit`() = test {

        val attempt = suspendCatchingFailures { client.query("SELECT 3000000000::int8 AS big", emptyList(), RowLimit.of(1)) { it.getValue<Int>("big") }.single() }

        assertThat(attempt).failedThrowing<IllegalStateException>()
    }

    @Test
    fun `reading a row after its parser returned`() = test {

        val row = client.query("SELECT 1 AS one", emptyList(), RowLimit.of(1)) { it }.single()

        val attempt = catchingFailures { row.getValue<Int>("one") }

        assertThat(attempt).failedThrowing<SqlAccessFailure.RowNoLongerReadable>()
    }

    // The server stops after one row past the cap, so the sequence shows how many rows it produced.
    @Test
    fun `reading at most one row past the cap`() = test {

        val sequence = name("rows_read")
        client.update("CREATE SEQUENCE $sequence")

        val attempt = suspendCatchingFailures { client.query("SELECT nextval('$sequence') FROM generate_series(1, 1000000)", emptyList(), RowLimit.of(10)) { }.toList() }
        val produced = client.query("SELECT last_value FROM $sequence", emptyList(), RowLimit.of(1)) { it.getValue<Long>("last_value") }.single()

        assertThat(attempt).failedThrowing<SqlAccessFailure.RowLimitExceeded>()
        assertThat(produced).isEqualTo(11L)
    }

    @Test
    fun `writing more rows than the cap reads`() = test {

        val table = name("capped")
        client.update("CREATE TABLE $table (n INT)")

        val attempt = suspendCatchingFailures { client.query("WITH written AS (INSERT INTO $table SELECT generate_series(1, 11) RETURNING n) SELECT n FROM written", emptyList(), RowLimit.of(10)) { }.toList() }
        val rows = client.query("SELECT count(*) AS n FROM $table", emptyList(), RowLimit.of(1)) { it.getValue<Long>("n") }.single()

        assertThat(attempt).failedThrowing<SqlAccessFailure.RowLimitExceeded>().prop(Throwable::message).isEqualTo("the query returned more than 10 rows; the statement may have changed data, and any change is committed")
        assertThat(rows).isEqualTo(11L)
    }

    @Test
    fun `calling a closed client`() = test {

        val closed = postgres.newSqlClient(Name("closed-client")).apply { close() }

        val read = suspendCatchingFailures { closed.query("SELECT 1", emptyList(), RowLimit.of(1)) { }.single() }
        val written = suspendCatchingFailures { closed.update("SELECT 1") }
        val transaction = suspendCatchingFailures { closed.inTransaction { } }
        val held = suspendCatchingFailures { closed.withConnection { } }

        listOf(read, written, transaction, held).forEach { assertThat(it).failedThrowing<SqlAccessFailure.SqlClientClosed>() }
    }

    // As the R2DBC client did: the server's row count, the rows a statement returned, or else the rows it changed, summed across statements.
    @Test
    fun `counting what statements returned or changed`() = test {

        val table = name("counted")
        client.update("CREATE TABLE $table (n INT)")

        val selected = client.update("SELECT n FROM generate_series(1, 3) AS n")
        val returned = client.update("INSERT INTO $table VALUES (1), (2) RETURNING n")
        val summed = client.update("INSERT INTO $table VALUES (3); UPDATE $table SET n = n + 10")
        val eachReturned = client.updateEach("UPDATE $table SET n = n + 1 WHERE n > :floor RETURNING n", listOf(listOf("floor" to 12), listOf("floor" to 100)))

        assertThat(selected).isEqualTo(3L)
        assertThat(returned).isEqualTo(2L)
        assertThat(summed).isEqualTo(4L)
        assertThat(eachReturned).containsExactly(1L, 0L)
    }

    @Test
    fun `reading a column that's null`() = test {

        val value = client.query("SELECT NULL::int8 AS nothing", emptyList(), RowLimit.of(1)) { it.getValueOrNull<Long>("nothing") }.single()

        assertThat(value).isNull()
    }

    @AfterAll
    fun stop() {

        client.close()
        postgres.stop()
    }

    // A name no other test in this class uses, for the tables and sequences each test creates.
    private fun name(prefix: String) = "${prefix}_${names.incrementAndGet()}"

    private companion object {
        // A value a row holds, which only the server's detail line names.
        const val ROW_VALUE = "holder-named-only-in-the-detail"
    }
}
