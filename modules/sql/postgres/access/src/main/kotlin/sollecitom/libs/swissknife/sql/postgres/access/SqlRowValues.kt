package sollecitom.libs.swissknife.sql.postgres.access

/**
 * The value of the column [columnName] as [TYPE], or nothing if it's null.
 * Whole numbers read at the width asked for, refusing a value that doesn't fit; `jsonb` and any other column read as text when [TYPE] is `String`; `timestamptz` reads as Kotlin's or Java's `Instant`.
 */
inline fun <reified TYPE : Any> SqlRow.getValueOrNull(columnName: String): TYPE? = valueOrNull(columnName, TYPE::class)

/** The value of the column [columnName] as [TYPE], refusing a null. */
inline fun <reified TYPE : Any> SqlRow.getValue(columnName: String): TYPE = checkNotNull(getValueOrNull<TYPE>(columnName)) { "the column '$columnName' is null" }

/** The value of the column [columnName] as the driver reads it, cast to [TYPE]. */
inline fun <reified TYPE> SqlRow.cast(columnName: String) = rawValueOrNull(columnName) as TYPE

fun SqlRow.booleanValue(columnName: String): Boolean = getValue(columnName)

/** Prints every column of this row with its value, for debugging, and returns the row. */
fun SqlRow.debugPrintRowContent(): SqlRow = also { println("Row: ${columnNames.joinToString { "$it=${rawValueOrNull(it)}" }}") }
