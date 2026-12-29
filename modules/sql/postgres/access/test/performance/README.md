# SQL Postgres Access performance tests

Streams 400 MB through a 256 MiB heap, and checks that a paused collector holds the server to at most three fetches. They run on their own, never in the build, which only compiles them: `./gradlew :sql-postgres-access-test-performance:performanceTest`.
