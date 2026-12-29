package sollecitom.libs.swissknife.sql.postgres.access.test.performance

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.take
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.sql.postgres.access.RowLimit
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings
import sollecitom.libs.swissknife.sql.postgres.access.getValue
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// Run under a 256 MiB heap by the performanceTest task.
@TestInstance(PER_CLASS)
class StreamingPerformanceTests {

    private val postgres = newPostgresContainer().apply { start() }
    private val client = postgres.newSqlClient(Name("streaming-performance-tests"), settings = SqlClientSettings(fetchSize = FETCH_SIZE, statementTimeout = 5.minutes))

    // 100,000 rows of 4 KiB each, about 400 MB, more than the heap holds at once.
    @Test
    fun `streaming more rows than the heap holds`() = test(timeout = 5.minutes) {

        var rows = 0L
        var bytes = 0L

        client.inTransaction {
            stream("SELECT repeat('x', 4096) AS payload FROM generate_series(1, 100000)", emptyList()) { it.getValue<String>("payload").length }.collect { length ->
                rows++
                bytes += length
            }
        }

        assertThat(rows).isEqualTo(100_000L)
        assertThat(bytes).isEqualTo(100_000L * 4096)
    }

    // The server produces a row only when a fetch asks for it, so the sequence counts the rows produced while the collector pauses.
    @Test
    fun `pausing a stream's collector`() = test(timeout = 1.minutes) {

        client.update("CREATE SEQUENCE IF NOT EXISTS produced")

        client.inTransaction {
            stream("SELECT nextval('produced') AS n FROM generate_series(1, 1000000)", emptyList()) { it.getValue<Long>("n") }.take(1).collect { delay(2.seconds) }
        }
        val produced = client.query("SELECT last_value FROM produced", emptyList(), RowLimit.of(1)) { it.getValue<Long>("last_value") }.single()

        assertThat(produced).isLessThanOrEqualTo(3L * FETCH_SIZE)
    }

    @AfterAll
    fun stop() {

        client.close()
        postgres.stop()
    }

    private companion object {
        const val FETCH_SIZE = 100
    }
}
