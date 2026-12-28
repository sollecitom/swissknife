-- Records that it ran; its commit then waits until the test opens the gate, an advisory lock the test holds (COMMIT_GATE_LOCK_KEY in PostgresFlywayMigratorTests).
-- Written to apply again on top of itself, so a second application shows as a second run instead of failing.
CREATE TABLE IF NOT EXISTS migration_runs
(
    id BIGSERIAL PRIMARY KEY
);

CREATE OR REPLACE FUNCTION wait_at_the_gate() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(4243);
    RETURN NULL;
END
$$;

DROP TRIGGER IF EXISTS wait_at_the_gate_on_commit ON migration_runs;

CREATE CONSTRAINT TRIGGER wait_at_the_gate_on_commit AFTER INSERT ON migration_runs DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION wait_at_the_gate();

INSERT INTO migration_runs DEFAULT VALUES;
