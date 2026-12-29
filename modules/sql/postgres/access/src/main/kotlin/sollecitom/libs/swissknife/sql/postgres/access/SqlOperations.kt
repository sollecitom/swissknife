package sollecitom.libs.swissknife.sql.postgres.access

import kotlinx.coroutines.flow.Flow

/** Marks what only this module implements: [SqlOperations], [SqlClient], [SqlTransaction] and [SqlRow] are used, never implemented, outside it. */
@RequiresOptIn(message = "Only sql-postgres-access implements this.", level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
annotation class SqlAccessImplementation

/**
 * What both a client and a transaction can run, with values bound by name (`:CUSTOMER_ID`, bound as `"CUSTOMER_ID" to value`) or by position (`$1`, bound as `"$1" to value`), never both in one statement.
 * A null is bound as [nullOf], so it carries its column's type. A transaction's operations always run in that transaction, whatever coroutine context calls them.
 */
@SubclassOptInRequired(SqlAccessImplementation::class)
interface SqlOperations {

    /**
     * At most [limit] rows of [sql], each parsed by [parse]: one round trip with no cursor outside a transaction, on the transaction's connection inside one.
     * More rows fail with [SqlAccessFailure.RowLimitExceeded] after reading at most one past the cap.
     */
    fun <ROW> query(sql: String, bindings: List<Pair<String, Any?>>, limit: RowLimit, parse: RowParser<ROW>): Flow<ROW>

    /**
     * Runs [sql], any statement, and returns the server's row count, as the R2DBC client did: rows changed, rows returned for a statement that returns rows (`SELECT`, `… RETURNING`), summed across the statements in [sql].
     * Rows returned are read through and dropped, but the driver reads them all into memory first.
     */
    suspend fun update(sql: String, bindings: List<Pair<String, Any?>> = emptyList()): Long

    /** Runs [sql] once for each set of [bindings], in one batch, and returns how many rows each run changed; a statement `… RETURNING` rows counts the rows it changed. */
    suspend fun updateEach(sql: String, bindings: List<List<Pair<String, Any?>>>): List<Long>
}

/** A client of one Postgres database, holding a pool of connections; created by [SqlAccessConfiguration.newClient], and closed by its owner. */
@SubclassOptInRequired(SqlAccessImplementation::class)
interface SqlClient : SqlOperations, AutoCloseable {

    /**
     * Runs [action] in one transaction, by default ([TransactionDefinition.default]) read-write at the server's isolation level, as the R2DBC client's `BEGIN READ WRITE` was: committed when it returns; rolled back when it throws or is cancelled.
     * A call inside another transaction of this client joins it, unless it asks for a higher isolation level, or explicitly for read-write inside a read-only transaction, which fails with [SqlAccessFailure.TransactionDefinitionConflict]; the default joins whatever the access.
     */
    suspend fun <RESULT> inTransaction(definition: TransactionDefinition = TransactionDefinition.default, action: suspend SqlTransaction.() -> RESULT): RESULT

    /**
     * Runs [action] with one connection, in autocommit, for this client's calls inside it. Inside a transaction it joins it.
     * A transaction inside it uses the held connection; while that transaction runs, calls from this scope fail with [SqlAccessFailure.ConnectionHeldByTransaction], and autocommit is restored when it ends.
     */
    suspend fun <RESULT> withConnection(action: suspend () -> RESULT): RESULT

    /** Closes the pool: every call after this fails with [SqlAccessFailure.SqlClientClosed]. */
    override fun close()

    companion object
}

/** One transaction of a [SqlClient]. */
@SubclassOptInRequired(SqlAccessImplementation::class)
interface SqlTransaction : SqlOperations {

    /**
     * The rows of [sql] from a server-side cursor, one fetch at a time; the next fetch starts once the collector has taken the one before, and the collector may run statements in this transaction between them.
     * Collecting it after the transaction ended fails with [SqlAccessFailure.ConnectionScopeEnded].
     */
    fun <ROW> stream(sql: String, bindings: List<Pair<String, Any?>>, parse: RowParser<ROW>): Flow<ROW>

    /** Rolls the whole transaction back, and fails its commit with [SqlAccessFailure.TransactionRolledBack]. */
    fun setRollbackOnly()

    val isRollbackOnly: Boolean
}

/** A row of a result, readable only while its parser runs; reading it afterwards fails with [SqlAccessFailure.RowNoLongerReadable]. */
@SubclassOptInRequired(SqlAccessImplementation::class)
interface SqlRow {

    val columnNames: List<String>

    /** The value of the column [columnName] as [type], or nothing if it's null; see [getValue] for the types read. */
    fun <VALUE : Any> valueOrNull(columnName: String, type: kotlin.reflect.KClass<VALUE>): VALUE?

    /** The value of the column [columnName] as the driver reads it, or nothing if it's null. */
    fun rawValueOrNull(columnName: String): Any?
}

/** Turns a [SqlRow] into a value, while the row is readable. */
fun interface RowParser<out ROW> {

    fun parse(row: SqlRow): ROW
}

/** How many rows a bounded read may return, from 1 to `Int.MAX_VALUE - 1`, so one row past the cap can always be read. */
@JvmInline
value class RowLimit private constructor(val maximum: Int) {

    companion object {

        /** The limit of [maximum] rows, refused outside 1 to `Int.MAX_VALUE - 1`. */
        fun of(maximum: Int): RowLimit {

            require(maximum in 1..<Int.MAX_VALUE) { "a row limit must be from 1 to ${Int.MAX_VALUE - 1}, but was $maximum" }
            return RowLimit(maximum)
        }
    }
}

/** A null of a column's type, so the server knows what it is. */
data class TypedNull(val type: Class<*>)

/** A null of type [T], such as `nullOf<Int>()`; a bare null is refused, since it carries no type. */
inline fun <reified T : Any> nullOf() = TypedNull(T::class.javaObjectType)

/** JSON text, bound as `jsonb`. */
@JvmInline
value class SqlJson(val text: String)
