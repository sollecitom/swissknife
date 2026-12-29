package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import org.postgresql.util.PGobject
import java.math.BigDecimal
import java.math.BigInteger
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.reflect.KClass
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/** The current row of [results], readable until [end] is called, as soon as its parser returns. */
@OptIn(SqlAccessImplementation::class)
internal class ResultRow(private val results: ResultSet, override val columnNames: List<String>) : SqlRow {

    @Volatile private var readable = true

    fun end() {
        readable = false
    }

    override fun rawValueOrNull(columnName: String): Any? = whileReadable { results.getObject(columnName) }

    override fun <VALUE : Any> valueOrNull(columnName: String, type: KClass<VALUE>): VALUE? = whileReadable {
        @Suppress("UNCHECKED_CAST")
        when (type) {
            Long::class -> wholeNumber(columnName)
            Int::class -> wholeNumber(columnName)?.let { fitting(columnName, it, Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()).toInt() }
            Short::class -> wholeNumber(columnName)?.let { fitting(columnName, it, Short.MIN_VALUE.toLong()..Short.MAX_VALUE.toLong()).toShort() }
            String::class -> results.getString(columnName)
            java.time.Instant::class -> results.getObject(columnName, OffsetDateTime::class.java)?.toInstant()
            kotlin.time.Instant::class -> results.getObject(columnName, OffsetDateTime::class.java)?.toInstant()?.toKotlinInstant()
            else -> results.getObject(columnName, type.javaObjectType)
        } as VALUE?
    }

    private fun wholeNumber(columnName: String): Long? = when (val value = results.getObject(columnName)) {
        null -> null
        is Long -> value
        is Int -> value.toLong()
        is Short -> value.toLong()
        is BigDecimal -> catchingFailures { value.longValueExact() }.getOrElse { throw IllegalStateException("the column '$columnName' holds a value that isn't a whole number in a Long", it) }
        is BigInteger -> catchingFailures { value.longValueExact() }.getOrElse { throw IllegalStateException("the column '$columnName' holds a value beyond a Long", it) }
        else -> error("the column '$columnName' holds a ${value::class.simpleName}, not a whole number")
    }

    private fun fitting(columnName: String, value: Long, range: LongRange): Long = value.also { check(it in range) { "the column '$columnName' holds a value beyond the type asked for, from ${range.first} to ${range.last}" } }

    private inline fun <T> whileReadable(read: () -> T): T {

        if (!readable) throw SqlAccessFailure.RowNoLongerReadable()
        return read()
    }

    companion object {

        /** The column names of [results], read once per result. */
        fun columnNamesOf(results: ResultSet): List<String> = results.metaData.let { metadata -> (1..metadata.columnCount).map(metadata::getColumnLabel) }
    }
}

/** Every row of [results] left, each parsed by [parse] while it's readable, up to [maximum] rows, or every row if there's no maximum; [advance] moves to the next row. */
internal fun <ROW> ResultSet.parsedRows(parse: RowParser<ROW>, maximum: Int = Int.MAX_VALUE, advance: () -> Boolean = ::next): List<ROW> {

    val columnNames = ResultRow.columnNamesOf(this)
    val rows = mutableListOf<ROW>()
    while (rows.size < maximum && advance()) {
        val row = ResultRow(this, columnNames)
        try {
            rows += parse.parse(row)
        } finally {
            row.end()
        }
    }
    return rows
}

/** Binds [value] as the parameter at [index]: a typed null as its type, JSON as `jsonb`, an instant as `timestamptz`, and anything else as the driver binds it. */
internal fun PreparedStatement.bind(index: Int, name: String, value: Any?) {

    when (value) {
        null -> throw IllegalArgumentException("Parameter '$name' is a bare null: bind nullOf<ColumnType>() instead, so the null carries the column type")
        is TypedNull -> setNull(index, sqlTypeOf(value.type))
        is SqlJson -> setObject(index, PGobject().apply { type = "jsonb"; this.value = value.text })
        is java.time.Instant -> setObject(index, OffsetDateTime.ofInstant(value, ZoneOffset.UTC))
        is kotlin.time.Instant -> setObject(index, OffsetDateTime.ofInstant(value.toJavaInstant(), ZoneOffset.UTC))
        else -> setObject(index, value)
    }
}

// The SQL type a null of [type] is sent as; a type the server can't be told is sent as unspecified, for the server to infer from where it's used.
private fun sqlTypeOf(type: Class<*>): Int = when (type) {
    Long::class.javaObjectType -> Types.BIGINT
    Int::class.javaObjectType -> Types.INTEGER
    Short::class.javaObjectType -> Types.SMALLINT
    Double::class.javaObjectType -> Types.DOUBLE
    Float::class.javaObjectType -> Types.REAL
    Boolean::class.javaObjectType -> Types.BOOLEAN
    String::class.java -> Types.VARCHAR
    BigDecimal::class.java -> Types.NUMERIC
    java.time.Instant::class.java, kotlin.time.Instant::class.java, OffsetDateTime::class.java -> Types.TIMESTAMP_WITH_TIMEZONE
    else -> Types.OTHER
}
