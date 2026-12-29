-- Records whether this migration's own session uses TLS.
CREATE TABLE migrations_over_tls AS SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid();
