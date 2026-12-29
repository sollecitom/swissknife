# SQL PostgreSQL Test Utils

Test utilities for PostgreSQL integration testing: `startAndApplyMigrations` starts a PostgreSQL Testcontainer and applies migrations through the container's resolved connection, as a migrator does, named `test-migrations` in the server's sessions unless the test names it.
