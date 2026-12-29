# SQL PostgreSQL Container

PostgreSQL Testcontainer setup: `PostgresContainer` configuration, server settings (`withServerSettings("ssl" to "on")`), and `SqlConnectionOptions` extraction from running containers for integration tests. `resolvedConnection(applicationName, defaultSslMode)` gives a `ResolvedPostgresConnection` to the container's database, checked as a configured one is, and `newSqlClient(applicationName)` a `SqlClient` (`sql-postgres-access`) of it, closed by its owner, one per test class.
