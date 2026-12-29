package sollecitom.libs.swissknife.sql.postgres.access

/** The failures this client raises itself, each printing as a sentence; the server's own errors arrive as the driver's `PSQLException`. */
sealed class SqlAccessFailure(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {

    /** A bounded read returned more than its [limit]. */
    class RowLimitExceeded(limit: RowLimit, insideATransaction: Boolean) : SqlAccessFailure(
        "the query returned more than ${limit.maximum} rows; the statement may have changed data, and " + if (insideATransaction) "any change is part of the open transaction" else "any change is committed"
    )

    /** A row was read after its parser returned. */
    class RowNoLongerReadable : SqlAccessFailure("the row was read after its parser returned, when it's no longer readable: read every value inside the parser")

    /** The server aborted the transaction, after a failed statement, so it was rolled back instead of committed. */
    class TransactionFailed(cause: Throwable? = null) : SqlAccessFailure("the transaction failed on the server, after a failed statement, so it was rolled back", cause)

    /** The transaction was marked rollback-only, so it was rolled back instead of committed. */
    class TransactionRolledBack : SqlAccessFailure("the transaction was marked rollback-only, so it was rolled back")

    /** A joined transaction asked for more than the transaction it joins gives. */
    class TransactionDefinitionConflict(asked: TransactionDefinition, given: String) : SqlAccessFailure("a transaction asking for $asked can't join the open transaction, which is $given")

    /** A statement in the transaction was cancelled and the server aborted the transaction, so it can only roll back. */
    class StatementCancelled : SqlAccessFailure("a statement in this transaction was cancelled and the server aborted the transaction, so it can only roll back")

    /** The commit failed with the connection, so whether it committed isn't known. */
    class CommitOutcomeUnknown(cause: Throwable) : SqlAccessFailure("the commit failed with the connection; it may have committed", cause)

    /** No connection came from the pool within the acquire timeout. */
    class ConnectionNotAcquired(details: String, cause: Throwable? = null) : SqlAccessFailure("no connection was acquired from the pool: $details", cause)

    /** A call used a transaction or a held connection after it ended. */
    class ConnectionScopeEnded : SqlAccessFailure("the transaction or held connection this call belongs to has ended")

    /** A call came through a held connection while a transaction inside it runs on that connection. */
    class ConnectionHeldByTransaction : SqlAccessFailure("the held connection is running a transaction: run this inside the transaction, or after it ends")

    /** A call came after the client was closed. */
    class SqlClientClosed : SqlAccessFailure("the SQL client is closed")
}
