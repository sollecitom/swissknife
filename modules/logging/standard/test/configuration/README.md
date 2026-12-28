# Logging Standard Test Configuration

Configures the standard logging (`configureLogging()` from `logging-standard-configuration`) once per test JVM, before any test runs, so no test changes the process-wide logging configuration itself. `TestLoggingConfiguration` is a JUnit Platform `LauncherSessionListener`, registered as a service provider, so it runs wherever this module is on a test runtime classpath.

`test-utils` carries it as a runtime dependency, so any test source set using `test-utils`, directly or through a module that carries it, such as `security-scan`, gets it with nothing to add. Only a test source set using none of them adds it itself, runtime-only:

```kotlin
dependencies {
    testRuntimeOnly(libs.swissknife.logging.standard.test.configuration)
    "containerBasedServiceTestRuntimeOnly"(libs.swissknife.logging.standard.test.configuration)
    "securityScanRuntimeOnly"(libs.swissknife.logging.standard.test.configuration)
}
```

The standard logging environment variables still override it, as do system properties of the same names: `LOGGING_LEVEL_DEFAULT` for the default minimum level, `LOGGING_LEVELS` for per-logger overrides (`org.example=DEBUG,org.other=WARN`), and `LOGGING_FORMAT` (`plain` or `json`). A test run that wants a different level sets one of them on its Gradle test task, never from inside a test.

Third-party libraries logging through SLF4J reach this configuration only when an SLF4J provider bridging to the swissknife logger is on the same classpath, such as `logger-slf4j-adapter`.
