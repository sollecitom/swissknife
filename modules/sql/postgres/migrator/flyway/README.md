# SQL Postgres Migrator Flyway

Postgres support for `sql-migrator-flyway`, at runtime: Flyway's Postgres module and the Postgres JDBC driver.

Migrators starting at once, such as one per instance of a service, take turns: before each migration a migrator takes a Postgres advisory lock, scoped to its transaction, and re-reads which migrations are applied, so each migration runs once. A migrator waiting for the lock tries again every second, about 50 times, before it fails. If a migrator dies or its connection is severed, its transaction rolls back and Postgres releases the lock, so there's never a stale lock to clean up. Advisory locks are scoped to the current database, so services sharing a Postgres server don't block each other.
