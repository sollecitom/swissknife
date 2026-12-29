# SQL PostgreSQL Pagination Utils

PostgreSQL-specific pagination utilities: `Entity` wrapper with primary key and `SqlEntityFilter` for building paginated SQL queries with sorting and filtering. `SqlClient.selectPage(source, …)` (`sql-postgres-access`) counts and reads one page from one snapshot, in a read-only repeatable-read transaction.
