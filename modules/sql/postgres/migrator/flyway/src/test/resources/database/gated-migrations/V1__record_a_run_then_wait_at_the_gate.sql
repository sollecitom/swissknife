-- Records that it ran, then waits until the test opens the gate, an advisory lock the test holds (BODY_GATE_LOCK_KEY in PostgresFlywayMigratorTests).
CREATE TABLE migration_runs
(
    id BIGSERIAL PRIMARY KEY
);

INSERT INTO migration_runs DEFAULT VALUES;

SELECT pg_advisory_xact_lock(4242);
