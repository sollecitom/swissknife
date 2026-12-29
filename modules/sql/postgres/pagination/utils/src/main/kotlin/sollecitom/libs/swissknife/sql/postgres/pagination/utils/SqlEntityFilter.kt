package sollecitom.libs.swissknife.sql.postgres.pagination.utils

import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.pagination.domain.Page
import sollecitom.libs.swissknife.pagination.domain.Pagination
import sollecitom.libs.swissknife.pagination.domain.order.SortOrder
import sollecitom.libs.swissknife.sql.postgres.access.RowLimit
import sollecitom.libs.swissknife.sql.postgres.access.RowParser
import sollecitom.libs.swissknife.sql.postgres.access.SqlClient
import sollecitom.libs.swissknife.sql.postgres.access.TransactionDefinition
import sollecitom.libs.swissknife.sql.postgres.access.getValue

interface SqlEntityFilter<ENTITY : Any> {

    fun SortOrder?.orderByClause(): String

    fun Name?.whereClause(sortOrder: SortOrder?): String

    fun Name?.whereQueryBindings(): Array<Pair<String, Any?>>

    fun List<Entity<ENTITY>>.continuationToken(count: Long, pagination: Pagination.Arguments): Name?
}

/**
 * One page of the rows of [source], a table or a join, with [fields] of each parsed by [parse], counted and read from one snapshot.
 * The filter says how rows are ordered, where the page starts, and what token continues after it.
 */
context(filter: SqlEntityFilter<T>)
suspend fun <T : Any> SqlClient.selectPage(source: String, pagination: Pagination.Arguments, sortOrder: SortOrder?, bindings: Set<Pair<String, Any?>>, fields: String = "*", parse: RowParser<Entity<T>>): Page<T> = with(filter) {
    require(pagination.limit > 0) { "Page size must be positive" }
    inTransaction(TransactionDefinition.snapshotRead) {
        val count = query("SELECT COUNT(*) AS n_records FROM $source", bindings.toList(), RowLimit.of(1)) { row -> row.getValue<Long>("n_records") }.single()
        val sql = "SELECT $fields FROM $source ${pagination.continuationToken.whereClause(sortOrder)} ORDER BY ${sortOrder.orderByClause()}"
        // One row past the page shows whether another page follows; the SQL limit bounds the read, so a page of Int.MAX_VALUE rows doesn't overflow a row cap.
        val entities = stream("$sql LIMIT ${pagination.limit.toLong() + 1}", bindings.toList() + pagination.continuationToken.whereQueryBindings(), parse).toList()
        val page = entities.take(pagination.limit)
        val continuationToken = if (entities.size > pagination.limit) page.continuationToken(count, pagination) else null
        Page(items = page.map { it.value }, information = Pagination.Information(count, continuationToken))
    }
}
