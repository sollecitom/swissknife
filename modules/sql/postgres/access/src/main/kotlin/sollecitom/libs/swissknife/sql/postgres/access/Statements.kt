package sollecitom.libs.swissknife.sql.postgres.access

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import sollecitom.libs.swissknife.kotlin.failure.policy.rethrowingAfter

/** A statement in JDBC's form with each set of its values in parameter order, checked before anything is sent. */
internal class SqlCall private constructor(val sql: String, val valueSets: List<List<Pair<String, Any?>>>, val returnsChangedRows: () -> Boolean) {

    fun bindTo(statement: PreparedStatement, values: List<Pair<String, Any?>>) = values.forEachIndexed { index, (name, value) -> statement.bind(index + 1, name, value) }

    companion object {

        /** [sql] with each of [bindingSets], refusing a binding missing, repeated, unused or a bare null. */
        fun ofEach(sql: String, bindingSets: List<List<Pair<String, Any?>>>): SqlCall {

            val statement = JdbcStatement.of(sql)
            val valueSets = bindingSets.map(statement::valuesOf)
            valueSets.flatten().firstOrNull { (_, value) -> value == null }?.let { (name, _) -> throw IllegalArgumentException("Parameter '$name' is a bare null: bind nullOf<ColumnType>() instead, so the null carries the column type") }
            return SqlCall(statement.sql, valueSets, returnsChangedRows = { statement.returnsChangedRows })
        }

        fun of(sql: String, bindings: List<Pair<String, Any?>>): SqlCall = ofEach(sql, listOf(bindings))
    }
}

/**
 * At most [limit] rows of [call], each parsed while it's readable; the server sends at most one row past the cap, and one past it fails.
 * Its statement has no fetch size (the client refuses `defaultRowFetchSize`), so the driver reads every row in `executeQuery`, which the statement's own cancel reaches, and moving through them never fetches:
 * a session cancel here would only risk reaching another caller's statement once the connection is back in the pool.
 */
internal fun <ROW> Connection.boundedRead(statements: StatementRegistry, call: SqlCall, limit: RowLimit, parse: RowParser<ROW>, insideATransaction: Boolean): List<ROW> = statements.register(prepareStatement(call.sql)).use { statement ->
    statement.maxRows = limit.maximum + 1
    call.bindTo(statement, call.valueSets.single())
    statement.executeQuery().use { results ->
        results.parsedRows(parse, maximum = limit.maximum).also { if (results.next()) throw SqlAccessFailure.RowLimitExceeded(limit, insideATransaction) }
    }
}

/** Runs [call] once, returning the server's row count summed across its statements, as R2DBC did: the rows a statement returned, or else the rows it changed. */
internal fun Connection.update(statements: StatementRegistry, call: SqlCall): Long = statements.register(prepareStatement(call.sql)).use { statement ->
    call.bindTo(statement, call.valueSets.single())
    var returnedRows = statement.execute()
    var count = 0L
    while (true) {
        if (returnedRows) {
            statement.resultSet.use { results -> while (results.next()) count++ }
        } else {
            val changed = statement.largeUpdateCount
            if (changed < 0) break
            count += changed
        }
        returnedRows = statement.moreResults
    }
    count
}

/** Runs [call] once for each of its value sets, in one batch, returning how many rows each run changed; a statement returning the rows it changes hands them to the driver's generated keys, which the batch drops. */
internal fun Connection.updateEach(statements: StatementRegistry, call: SqlCall): List<Long> {

    if (call.valueSets.isEmpty()) return emptyList()
    val prepared = if (call.returnsChangedRows()) prepareStatement(call.sql, Statement.RETURN_GENERATED_KEYS) else prepareStatement(call.sql)
    return statements.register(prepared).use { statement ->
        call.valueSets.forEach { values ->
            call.bindTo(statement, values)
            statement.addBatch()
        }
        statement.executeLargeBatch().toList()
    }
}

/** A server-side cursor over [call]'s rows, read [fetchSize] rows a fetch; it needs a connection inside a transaction. */
internal class Cursor private constructor(val statement: PreparedStatement, private val results: ResultSet, private val fetchSize: Int) : AutoCloseable {

    /** The rows of the next fetch, each parsed while it's readable; fewer than a fetch's worth means there are no more. Each move to a row is cancellable through [connection]'s session, since it may fetch. */
    fun <ROW> nextFetch(connection: Connection, statements: StatementRegistry, parse: RowParser<ROW>): List<ROW> = results.parsedRows(parse, maximum = fetchSize) { statements.fetching(connection) { results.next() } }

    override fun close() = statement.close()

    companion object {

        /** Opens the cursor and reads its first fetch from the server, registering its statement with [statements]. */
        fun open(connection: Connection, statements: StatementRegistry, call: SqlCall, fetchSize: Int): Cursor {

            val statement = statements.register(connection.prepareStatement(call.sql))
            return rethrowingAfter(cleanUp = { statement.close() }) {
                statement.fetchSize = fetchSize
                call.bindTo(statement, call.valueSets.single())
                Cursor(statement, statement.executeQuery(), fetchSize)
            }
        }
    }
}
