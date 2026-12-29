# SQL Migrator Flyway

Flyway-based implementation of `SqlDatabaseMigrator`: `SqlDatabaseMigrator.flyway(database)` applies the versioned SQL migrations under `database/migrations` on the classpath, named as Flyway expects (`V1__create_orders.sql`, `V2__index_orders_by_customer.sql`), and records them in the `flyway_schema_history` table.

1. The `database` is a `FlywayDatabase`, provided by each database's own module together with Flyway's support for it, such as `FlywayDatabase.postgres(connection)` in `sql-postgres-migrator-flyway`. It gives the data source the migrator connects through and the settings that database needs, such as how migrators take turns, and the migrator logs it, which prints where the database is, never its credentials.
2. A migration whose file name doesn't follow the convention, or a location that doesn't exist, fails the run, where Flyway would otherwise skip it with a warning and leave the schema behind.
3. Placeholders are off: a migration's text runs as written, `${` included.
4. A migrator waits for the migrations lock for up to 5 minutes each time it needs it. Flyway counts the wait in tries a second apart and keeps the count in a process-wide static, which each run sets. A migrator holding the lock takes it again within milliseconds of finishing each migration, so in practice a waiting migrator's 5 minutes usually has to cover the holder's whole remaining run.
5. A failed run throws Flyway's `FlywayException`, naming what failed.
6. This module holds no database's driver or modules, so a migrator brings only the database it migrates: the build fails if the Postgres driver, Flyway's Postgres support or a `sql-postgres-*` module reaches its compile or runtime classpath (`verifyNoDatabaseSpecificDependencies`).
