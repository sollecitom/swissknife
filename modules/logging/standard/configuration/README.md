# Logging Standard Configuration

Standard logging configuration utilities: `LogFormat` (text/JSON), `LoggingCustomizer`, `StandardLoggingConfiguration`, and `configureLogging` function for setting up the logging framework with consistent defaults.

`configureLogging()` configures `JvmLoggerFactory` unless given another `loggerFactory`. Its default per-logger levels quieten chatty third-party libraries, under the logger names they really use: Pulsar's client implementation logs only errors, under both its unshaded package and the relocated package of the shaded client artifacts (`org.apache.pulsar.shade.org.apache.pulsar.client.impl`). The `LOGGING_LEVELS` environment variable overrides any of them.

Tests never call `configureLogging` themselves, since that changes the logging of every test running in the same JVM: they take `logging-standard-test-configuration` as a runtime-only dependency, which configures logging once, before any test runs.
