# SQL Reactive Utils

Reactive SQL utilities using R2DBC and Spring Data R2DBC: `RowParser` for mapping rows, statement binding helpers, `SqlConnectionOptions` extensions creating (pooled) R2DBC clients, `shutdown()` on a `DatabaseClient` and on one held with its readiness check, each a step of a service's shutdown (`LifecycleManager.stopAll`) logged under the name of `DatabaseClient`, and the `WithSqlConnectivity` trait.
