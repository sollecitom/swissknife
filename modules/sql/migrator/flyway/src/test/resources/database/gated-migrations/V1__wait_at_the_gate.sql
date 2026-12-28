-- Waits until the test opens the gate, an advisory lock the test holds (GATE_LOCK_KEY in FlywayDatabaseMigratorTests).
SELECT pg_advisory_xact_lock(4242);
