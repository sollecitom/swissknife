# SQL Postgres Migrator Flyway

Postgres for `sql-migrator-flyway`: `FlywayDatabase.postgres(connection)`, Flyway's Postgres support and the Postgres JDBC driver. The connection is a `ResolvedPostgresConnection` (`sql-postgres-connection`), so a bad URL option or contradicting timeouts refuse start-up before Flyway runs, and opening the connection is bounded by its connection, response and login timeouts. Once open, the connection waits for the server as long as a migration takes.

A migrator starter builds its own `PostgresConnectionConfiguration(root)` and resolves it with the migrator's name, which the server's sessions show, so the migrator needs no client or pool.

## Taking turns

Migrators starting at once, such as one per instance of a service, take turns through a session-level [advisory lock](https://www.postgresql.org/docs/current/explicit-locking.html#ADVISORY-LOCKS), held on the one connection a migrator uses. Before each migration a migrator takes the lock and re-reads which migrations are applied, so a migration another migrator applied meanwhile isn't applied again. Each migration that can run in a transaction commits in the same transaction as the history row recording it, so a migrator that dies leaves the migration either applied and recorded, or neither.

If a migrator dies or its connection is severed, Postgres releases the lock when the session ends, and the next migrator takes it. Advisory locks are scoped to the current database, so services sharing a Postgres server don't block each other.

Flyway's default, a lock scoped to a transaction, isn't used: it runs migrations on a second connection, so a migration and its history row commit separately (a migrator dying between the two leaves the migration applied but unrecorded, and the next migrator applies it again), and `CREATE INDEX CONCURRENTLY` waits for ever on the transaction the migrator holds open on its first connection.

A session-level lock needs the migrator to keep its own server session. Behind a pooler that hands a session to another client after each transaction, such as PgBouncer in transaction mode, the lock would be taken and released in sessions other clients share, so migrators must connect to Postgres directly, as the services' Helm charts do.

## Migrations that can't run in a transaction

A statement Postgres refuses to run in a transaction, such as `CREATE INDEX CONCURRENTLY`, makes Flyway run its whole migration outside one, so nothing in it rolls back on a failure. So:

1. Put each such statement in a migration of its own, alone.
2. Never write `CREATE INDEX CONCURRENTLY IF NOT EXISTS`. A build that fails or is interrupted leaves an index marked invalid, which `IF NOT EXISTS` would then keep as if it were built, so the migration would pass on the next run with no usable index.
