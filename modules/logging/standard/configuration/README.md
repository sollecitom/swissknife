# Logging Standard Configuration

Standard logging configuration utilities: `LogFormat` (text/JSON), `LoggingCustomizer`, `StandardLoggingConfiguration`, and `configureLogging` function for setting up the logging framework with consistent defaults.

`StandardLoggingConfiguration` declares the logging settings as typed keys, each with its default: `minimumLoggingLevel` (`logging.level.default`, the environment variable `LOGGING_LEVEL_DEFAULT`, default `INFO`), `minimumLoggingLevelOverrides` (`logging.levels`, `LOGGING_LEVELS`, such as `org.example=DEBUG,org.other=WARN`, merged over the default per-logger levels) and `logFormat` (`logging.format`, `LOGGING_FORMAT`, `plain` or `json`, default `plain`). Levels and formats are read in any case. A value a setting doesn't accept, an empty level among them, is refused, every problem at once, naming the setting without printing the value. It reads from an `Environment`, the process's JVM properties over its environment variables unless given one, so a test passes an environment of its own instead of changing the process's.

`configureLogging()` configures `JvmLoggerFactory` unless given another `loggerFactory`. Its default per-logger levels quieten chatty third-party libraries, under the logger names they really use: Pulsar's client implementation logs only errors, under both its unshaded package and the relocated package of the shaded client artifacts (`org.apache.pulsar.shade.org.apache.pulsar.client.impl`). The `LOGGING_LEVELS` environment variable overrides any of them.

Tests never call `configureLogging` themselves, since that changes the logging of every test running in the same JVM: they take `logging-standard-test-configuration` as a runtime-only dependency, which configures logging once, before any test runs.
