# SQL PostgreSQL Utils

PostgreSQL-specific utilities: `PostgresReadinessCheck` verifying PostgreSQL database connectivity, and `DatabaseClient.withReadinessCheck()` pairing a client of a Postgres database with that check. The client itself comes from `SqlConnectionConfiguration.newClient` in `sql-reactive-utils`.
