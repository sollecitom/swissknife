# SQL PostgreSQL Container

PostgreSQL Testcontainer setup: `PostgresContainer` configuration, server settings (`withServerSettings("ssl" to "on")`), and `SqlConnectionOptions` extraction from running containers for integration tests. `resolvedConnection(applicationName)` gives a `ResolvedPostgresConnection` to the container's database, checked as a configured one is.
