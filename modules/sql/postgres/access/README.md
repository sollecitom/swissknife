# SQL Postgres Access

A coroutine client of one Postgres database, over JDBC and a HikariCP pool, its blocking calls on virtual threads. A repository reads like SQL with values bound by name, and nothing about threads, pools or cursors.

```kotlin
val client = SqlAccessConfiguration(root = "postgres").newClient(environment, applicationName = Name("orders-service"))

val order = client.query("SELECT id, total FROM orders WHERE id = :ID", listOf("ID" to id), RowLimit.of(1)) { row -> Order(row.getValue<Long>("id"), row.getValue<Long>("total")) }.singleOrNull()

client.inTransaction(TransactionDefinition.readWrite) {
    update("UPDATE orders SET total = :TOTAL WHERE id = :ID", listOf("TOTAL" to total, "ID" to id))
    stream("SELECT id FROM order_lines WHERE order_id = :ID", listOf("ID" to id)) { it.getValue<Long>("id") }.collect { line -> … }
}
```

## Calls

1. `query(sql, bindings, limit, parse)` is a bounded read: at most `limit` rows (`RowLimit.of(n)`, 1 to `Int.MAX_VALUE - 1`), one round trip with no cursor outside a transaction. One row past the cap fails with `RowLimitExceeded`, after the server produced at most that one extra row; outside a transaction the failure says the statement may have changed data, and any change is committed.
2. `stream(sql, bindings, parse)` exists only on a transaction: rows come from a server-side cursor, `<root>.fetch.size` at a time, the next fetch only once the collector took the one before. The collector may run statements in the same transaction while it reads.
3. `update` returns the server's row count, as the R2DBC client did: the rows a statement returned (`SELECT`, `… RETURNING`), or else the rows it changed, summed across the statements it runs. Rows returned are counted and dropped, but the driver reads them all into memory first, so `update` isn't for a large `SELECT`. `updateEach` runs every set of bindings in one batch and returns how many rows each run changed, `… RETURNING` included.
4. `inTransaction(definition) { … }` commits when the block returns and rolls back when it throws or is cancelled; a rollback that fails is added to what ended the block as a suppressed exception, never in its place. The default definition is `TransactionDefinition.default`: it begins a transaction at the server's isolation level and `READ WRITE`, as the R2DBC client's `BEGIN READ WRITE` did, and inside another transaction it joins whatever that one's access, as Spring did, so a read-only transaction's inner calls that only read still work. `TransactionDefinition.serverDefault` sends a plain `BEGIN`. A call inside another transaction of the same client joins it, unless it asks for more than it gives (a higher isolation, or an explicit `readWrite` inside a read-only transaction): `TransactionDefinitionConflict`. A joined call's exception caught by the outer one doesn't roll it back; `setRollbackOnly()` does, failing the commit with `TransactionRolledBack`.
5. `withConnection { … }` holds one connection, in autocommit, for this client's calls inside it. A transaction inside it uses the held connection; while it runs, calls through the outer scope fail at once with `ConnectionHeldByTransaction`, and autocommit is back when it ends.
6. A transaction's own operations always run in that transaction, whatever coroutine calls them; a client's calls find their scope through a context key of that client only, so another client's calls never join it.

Statements go to the server as written, margins included: unlike the R2DBC client's `execute`, nothing trims a `|` margin.

Bindings are named (`:NAME`, bound as `"NAME" to value`) or positional (`$1`, bound as `"$1" to value`), never both in one statement; binding a name twice, leaving one unbound, or binding one the statement doesn't name is refused. A null is bound as `nullOf<T>()`; a bare null is refused. `SqlJson(text)` binds `jsonb`; Kotlin's and Java's `Instant` bind as `timestamptz`. A literal `?`, such as `jsonb`'s operator, is written as it is. Quoted text, identifiers, dollar quotes and nested comments are read with the driver's own lexer; `::` is a cast, and inside a subscript every colon is a slice, so parameters there are positional.

Rows: `getValue<T>`, `getValueOrNull<T>`, `cast<T>` and `booleanValue`. Whole numbers read at the width asked for, refusing a value that doesn't fit; `jsonb` reads as text; `timestamptz` reads as `Instant`. A row is readable only while its parser runs: reading it afterwards fails with `RowNoLongerReadable`.

## Failures

The server's errors arrive as the driver's `PSQLException`, whose message is the server's severity and message without its detail line, which can carry row values; `serverErrorMessage` still has it. The client's own are `SqlAccessFailure`s, each printing as a sentence: `RowLimitExceeded`, `RowNoLongerReadable`, `TransactionFailed` (the server aborted the transaction, so a commit rolls back instead), `TransactionRolledBack`, `TransactionDefinitionConflict`, `StatementCancelled`, `CommitOutcomeUnknown` (the commit failed with the connection, so it may have committed), `ConnectionNotAcquired` (naming the pool's state), `ConnectionScopeEnded`, `ConnectionHeldByTransaction` and `SqlClientClosed`.

## Cancellation

A cancelled call cancels its own statement on the server, never another, and returns everything it held: its connection, its cursor, its transaction. A fetch of a stream after the first is cancelled through the session, since the driver doesn't mark it running; the connection's lock makes that the call's own fetch. A call cancelled before its task starts runs nothing. It waits for the statement to return: about a round trip on a healthy server, up to the socket timeout on one that stopped answering. A cancelled statement that aborted its transaction dooms it: later statements fail with `StatementCancelled`, and it rolls back. A cancel that lands after the statement finished, or a stream ended by `first()` between fetches, leaves the transaction usable. A commit is never cancelled midway. A statement or an acquisition whose task the client's dispatcher refuses fails with `IllegalStateException`, never as a cancellation. A call's last steps (commit, rollback, releasing a scope's connection, closing a cursor, cancelling a statement and waiting for it) still run once the dispatcher refuses them, on Dispatchers.IO, and the warm-up still puts the pool's minimum idle back, so an application that shuts its executor down before closing the client leaves no transaction open and no connection held. Pool acquisition is never interrupted: a caller that leaves first lets the task return the connection when it comes.

SQL that raises `statement_timeout` itself, with `SET`, is outside these bounds. So is a parser that never returns: a cancel reaches the server, not the parser, so the call waits for it, holding its connection.

## Settings

Under `<root>`, beside the connection's (`sql-postgres-connection` and `sql-domain`):

| Setting | Default | Meaning |
|---|---|---|
| `<root>.pool.maximum.size` | derived | the most connections the pool holds: 10, or the initial size if larger, as r2dbc-pool derived it |
| `<root>.pool.acquire.timeout` | `10s` | how long a call waits for a connection, exactly, including values under HikariCP's 250ms floor |
| `<root>.pool.initial.size` | derived | how many connections the pool opens at first use, and again when it finds none idle and fewer than this many open: 10, or the maximum size if smaller |
| `<root>.pool.minimum.idle` | `0` | idle connections kept however long they idle |
| `<root>.pool.idle.timeout` | `30m` | how long a connection beyond the minimum may idle, at least `10s` |
| `<root>.pool.maximum.lifetime` | `unlimited` | how long a connection may live, at least `30s` |
| `<root>.statement.timeout` | `30s` | how long the server lets each statement run |
| `<root>.transaction.idle.timeout` | the server's | how long the server lets a transaction idle between statements: a duration, `off`, or, unset, whatever the server sets; a duration is recommended for services streaming to slow consumers |
| `<root>.socket.timeout` | derived | how long each read on an open connection waits: the statement timeout plus 10s, or a duration above it |
| `<root>.fetch.size` | `1000` | rows per fetch of a stream |

Start-up refuses, every problem at once: a value outside its range, the pool's floors (which HikariCP would reset silently), a minimum idle above the maximum, an initial size above the maximum when both are set, and a socket timeout no longer than the statement timeout. `clientSettings(environment)` returns the effective settings, printable without secrets.

The client opens connections without TLS unless the URL asks for it, as the R2DBC client did, and pins `logServerErrorDetail=false`. Beside the URL options refused for every user of a connection, it refuses those that would break its own promises, or that its pool or the statements it runs on each new connection override: `logServerErrorDetail` other than `false`; `readOnly=true` (use a read-only transaction definition); `autosave` other than `never`, which would let a transaction commit after a failed statement; `preferQueryMode=simple`, which would read a stream all at once; `reWriteBatchedInserts=true`, which would lose `updateEach`'s counts; `statement_timeout` or `idle_in_transaction_session_timeout` in `options`; `maxSize` and `maxAcquireTime`, the R2DBC pool's options, replaced by `<root>.pool.maximum.size` and `<root>.pool.acquire.timeout`; `defaultRowFetchSize`, replaced by `<root>.fetch.size`; and `cancelSignalTimeout=0`, which would let a cancelled call wait for ever. Every other option tunes the driver, and passes through.

## Pool

The pool opens nothing at start. When an acquisition finds no idle connection and the one it opens leaves fewer than `max(minimum idle, initial size)` open, the client raises HikariCP's minimum idle to that number and queues one HikariCP connection opener per missing connection, so HikariCP opens them one at a time, lending each new or returned one to whoever waits first, the caller first; the client holds none. It puts the configured minimum idle back once the pool holds that many, or after the login timeout, so a pool that can't grow (a connection limit, logins that fail) stops trying while callers share what it has. Queueing the openers uses `HikariPool.addBagItem`, HikariCP's own hook, public on its pool class but not a documented API; only the warm-up tests guard it, and the update flow moves HikariCP's version on its own, so a failing warm-up test after an update points here first. HikariCP opens connections one at a time, so warming 10 takes about 10 logins in sequence. A connection idle over 0.5s is checked with a round trip before it's lent, which HikariCP can't turn off.

## Lifecycle

Readiness: `client.withReadinessCheck()` pairs it with a `PostgresReadinessCheck` running `SELECT 1`. `shutdown()` closes the pool as a step of a shutdown in progress; `close()` closes it at once, and every call after that fails with `SqlClientClosed`. `SqlClient.of(options, settings, applicationName)` makes a client in code, its settings (`SqlClientSettings`, where each derived or unlimited value is its own case) always given,, checked as a configured one is; test kits use `PostgresDockerContainer.newSqlClient(applicationName)` (`sql-postgres-container`).
