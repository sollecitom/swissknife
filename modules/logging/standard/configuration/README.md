# Logging Standard Configuration

Standard logging configuration utilities: `LogFormat` (text/JSON), `LoggingCustomizer`, `StandardLoggingConfiguration`, and `configureLogging` function for setting up the logging framework with consistent defaults.

`StandardLoggingConfiguration` declares the logging settings as typed keys, each with the default it takes when nothing sets it:

1. `minimumLoggingLevel`: `logging.level.default`, the environment variable `LOGGING_LEVEL_DEFAULT`, default `INFO`.
2. `minimumLoggingLevelOverrides`: `logging.levels`, `LOGGING_LEVELS`, such as `org.example=DEBUG,org.other=WARN`, each over `defaultMinimumLoggingLevelOverrides`. Those quieten chatty third-party libraries under the logger names they really use: Pulsar's client implementation logs only errors, under both its unshaded package and the relocated package of the shaded client artifacts (`org.apache.pulsar.shade.org.apache.pulsar.client.impl`).
3. `logFormat`: `logging.format`, `LOGGING_FORMAT`, `plain` or `json` (`LogFormat.JSON.configurationValue`), default `plain`.

Levels and formats are read in any case. A value a setting doesn't accept is refused, every problem at once, naming the setting without printing the value; an empty `LOGGING_LEVEL_DEFAULT` is refused too, since an empty value never means the default.

`StandardLoggingConfiguration(environment)` reads a given environment; `StandardLoggingConfiguration.fromProcessEnvironment()` reads this process's JVM properties over its environment variables, as `configureLogging()` does. `configureLogging(environment)` reads a given one. Both configure `JvmLoggerFactory` unless given another `loggerFactory`.

Tests never call `configureLogging` themselves, since that changes the logging of every test running in the same JVM: they take `logging-standard-test-configuration` as a runtime-only dependency, which configures logging once, before any test runs.
