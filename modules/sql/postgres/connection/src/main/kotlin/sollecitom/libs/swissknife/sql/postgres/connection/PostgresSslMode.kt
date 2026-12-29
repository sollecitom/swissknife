package sollecitom.libs.swissknife.sql.postgres.connection

/** A TLS mode for a connection to Postgres, as the driver's `sslmode` option names it in [driverName]. */
enum class PostgresSslMode(val driverName: String) {

    Disable("disable"),
    Allow("allow"),
    Prefer("prefer"),
    Require("require"),
    VerifyCa("verify-ca"),
    VerifyFull("verify-full"),
}
