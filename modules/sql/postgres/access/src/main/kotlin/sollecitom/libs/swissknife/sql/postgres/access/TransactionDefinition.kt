package sollecitom.libs.swissknife.sql.postgres.access

/** What a transaction asks for: an [isolation] level and an [access] mode, each either the server's default, sending nothing, or explicit, sent with `SET TRANSACTION` as it begins. */
data class TransactionDefinition(val isolation: Isolation, val access: Access) {

    /** How a transaction is isolated from others, in Postgres's levels; `READ_UNCOMMITTED` runs as `READ_COMMITTED`. */
    enum class Isolation(internal val sql: String?, internal val rank: Int) {

        /** The role's or the database's `default_transaction_isolation`. */
        ServerDefault(sql = null, rank = -1),
        ReadUncommitted(sql = "READ UNCOMMITTED", rank = 0),
        ReadCommitted(sql = "READ COMMITTED", rank = 0),
        RepeatableRead(sql = "REPEATABLE READ", rank = 1),
        Serializable(sql = "SERIALIZABLE", rank = 2),
    }

    /** Whether a transaction may write. */
    enum class Access(internal val sql: String?) {

        /** The role's or the database's `default_transaction_read_only`. */
        ServerDefault(sql = null),
        ReadWrite(sql = "READ WRITE"),
        ReadOnly(sql = "READ ONLY"),

        /**
         * Differs from [ReadWrite] only when joining: inside another transaction it joins whatever that one's access, as Spring's default joined without checking, so a read-only transaction's inner calls that only read still work.
         * Beginning a transaction, both send `READ WRITE`.
         */
        ReadWriteUnlessJoining(sql = "READ WRITE"),
    }

    // The statement beginning this transaction sends, or nothing for a plain BEGIN.
    internal val setTransactionStatement: String? get() = listOfNotNull(isolation.sql?.let { "ISOLATION LEVEL $it" }, access.sql).takeIf { it.isNotEmpty() }?.joinToString(prefix = "SET TRANSACTION ", separator = ", ")

    companion object {

        /** What `inTransaction` asks for unless told otherwise, as the R2DBC client's `BEGIN READ WRITE` did: read-write at the server's isolation when it begins a transaction, and inside another, joining it whatever its access. */
        val default = TransactionDefinition(Isolation.ServerDefault, Access.ReadWriteUnlessJoining)

        /** Both of the server's defaults: a plain `BEGIN`. */
        val serverDefault = TransactionDefinition(Isolation.ServerDefault, Access.ServerDefault)

        /** The server's default isolation, explicitly read-write: inside a read-only transaction, refused. */
        val readWrite = TransactionDefinition(Isolation.ServerDefault, Access.ReadWrite)

        /** One snapshot for every read, writing nothing: `REPEATABLE READ`, `READ ONLY`. */
        val snapshotRead = TransactionDefinition(Isolation.RepeatableRead, Access.ReadOnly)
    }
}
