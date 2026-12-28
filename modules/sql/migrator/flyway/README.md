# SQL Migrator Flyway

Flyway-based implementation of `SqlDatabaseMigrator`: `SqlDatabaseMigrator.flyway(connectionOptions)` applies the versioned SQL migrations under `database/migrations` on the classpath, named as Flyway expects (`V1__create_orders.sql`, `V2__index_orders_by_customer.sql`), and records them in the `flyway_schema_history` table.

A migration whose file name doesn't follow that convention, or a location that doesn't exist, fails the run, where Flyway would otherwise skip it with a warning and leave the schema behind. The database's own support comes from a module per database, such as `sql-postgres-migrator-flyway`, at runtime.
