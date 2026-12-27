# Swissknife

A collection of modular general-purpose libraries. Nothing specific to a company should appear here.

### Protected value compatibility

The AES-GCM factory now authenticates the field name and typed owner in a versioned binding. The reader also handles the earlier owner-only format. Upgrade readers before producing the new format. Older readers cannot authenticate new values. For existing data, the original field name cannot be authenticated retroactively. Validate it against a trusted source before re-encrypting.

### Configuration and service modules

Declare `configuration-domain` for `Environment`, typed keys and named sections. Consumers can read `EnvironmentKey.servicePort(environment)`, use optional keys and defaults, or define a `KeyType` with a conversion function. Conversion errors name the property without printing its value. Tests can use `Environment.from("service.port" to "8080")`.

A starter declares `configuration-http4k` as an implementation dependency and calls `StandardEnvironment()`. Earlier YAML files take priority over later ones, then JVM properties, OS variables and defaults. The old `configuration-utils` imports move to `sollecitom.libs.swissknife.configuration.domain` and `sollecitom.libs.swissknife.configuration.http4k`.

Use `service-domain` for lifecycle and identity. A module serving HTTP endpoints also declares `service-http-domain` and imports `sollecitom.libs.swissknife.service.http.domain.ServiceModuleWithHttpDrivingAdapter`.

A service made of modules is a `ModuleHost`, declared by its private implementation class alongside `WebService`, which is all its callers see: module factories extend `ModuleHost`, and the service starts its modules with `modules.start()` and stops them with `modules.shutdown()`. `httpEndpoints` on the host gathers the modules' HTTP endpoints and the OpenAPI endpoint. A service stops through a `LifecycleManager` it supplies, typically `LifecycleManager by LifecycleManager.standard`, with `override suspend fun stop() = stopAll { … }`. Inside `stopAll`, every lifecycle component stops with `shutdown()`, which logs stopping, stopped or failed to stop under the component's own class name, the same logger its own `companion object : Loggable()` uses. `stopAll` runs without cancellation and runs every step; if any component failed to stop, it then throws one `ShutdownFailedException` naming each of them and carrying each failure, so a resource left open never goes unnoticed. Clients held with their readiness check (`ClientAndCheck<PulsarClient>`, `ClientAndCheck<DatabaseClient>`) and a `MeterRegistry` (`micrometer-utils`) have the same `shutdown()`, logging under their type's name. Call it on the Pulsar pair, never on `PulsarClient` itself: the client's own `shutdown()` member closes abruptly, logs nothing and can throw. `stopOnJvmShutdown()` logs a failed stop instead of letting it escape the JVM's shutdown hook. Lifecycle types (`Startable`, `Stoppable` and what extends them) carry no logger of their own: a component logs through its companion object, and shared library code reaches a component's logger through `logger-extensions`, which only that code depends on.

Driven adapters' clients come from the environment, where their configuration says: `newClient(environment)` on a `PulsarClientConfiguration` (in `pulsar-utils`) or on a `SqlConnectionConfiguration` (in `sql-reactive-utils`, giving a pooled client) creates a new client, with a builder customizer applied last. `withReadinessCheck()` pairs a client with its readiness check (in `pulsar-utils` for a `PulsarClient`, in `sql-postgres-utils` for a Postgres `DatabaseClient`), so a service reads `ServiceProperties.pulsar.newClient(environment).withReadinessCheck()`. A service declares where each client is configured once, as a `PulsarClientConfiguration` (`pulsar-domain`, which doesn't bring the Pulsar client) or a `SqlConnectionConfiguration` (`sql-domain`), and passes it to anything that needs its keys. A set of them gives the health adapter's checks (`HealthHttpDrivingAdapter.create(environment, meterRegistry, checks = drivenAdapters)`) and the startup check (`drivenAdapters.checkReadiness(timeout = EnvironmentKey.startupReadinessTimeout(environment))`); each counts a check as failed once it runs past its own bound.

Every setting a library reads is typed, declared with its default and meaning by the component that reads it, and changed from any source of the environment; durations carry their unit (`30s`, `5m`). The settings with defaults:

| Setting | Default | Declared by | Meaning |
|---|---|---|---|
| `<root>.connection.timeout`, `<root>.operation.timeout`, `<root>.lookup.timeout` | `30s` each | `PulsarClientConfiguration` (`pulsar-domain`) | how long a Pulsar client waits for a connection, an operation and a topic lookup; the lookup timeout is its own setting, never derived from the operation timeout |
| `<root>.configuration.<name>` | Pulsar's own | `PulsarClientConfiguration` | any other of Pulsar's client settings by the name `ClientBuilder.loadConf` accepts; an unknown name is refused, and so is a setting given both here and by its typed key |
| `<root>.connection.timeout` | `30s` | `SqlConnectionConfiguration` (`sql-domain`) | how long opening a database connection may take |
| `<root>.pool.initial.size`, `<root>.pool.maximum.size` | `10` each | `SqlConnectionConfiguration` | how many connections the pool opens at start and holds at most |
| `<root>.pool.acquire.timeout` | `10s` | `SqlConnectionConfiguration` | how long a caller waits for a free pooled connection before it fails, instead of waiting for ever on an exhausted pool |
| `<root>.pool.maximum.idle.time` | `30m` | `SqlConnectionConfiguration` | how long a connection may stay idle in the pool |
| `startup.readiness.timeout` | `30s` | `service-domain` | how long a starting service waits for its driven adapters to report ready, client warm-up included |
| `health.readiness.timeout` | `5s` | `HealthHttpDrivingAdapter` (`web-api-utils`) | how long each of the health endpoint's readiness checks may take; keep it below the orchestrator's probe timeout |
| `shutdown.grace.period` | `30s` | `ProcessHalter.fromEnvironment` (`service-domain`) | how long a halted process waits for an orderly exit before it's forced to stop |
| `logging.level.default` (`LOGGING_LEVEL_DEFAULT`) | `INFO` | `StandardLoggingConfiguration` (`logging-standard-configuration`) | the level a logger logs from unless an override names it |
| `logging.levels` (`LOGGING_LEVELS`) | none | `StandardLoggingConfiguration` | per-logger levels, such as `org.example=DEBUG,org.other=WARN`, merged over the default ones |
| `logging.format` (`LOGGING_FORMAT`) | `plain` | `StandardLoggingConfiguration` | `plain` text or `json` |

A group of settings read together (`PulsarClientConfiguration.settings`, `SqlConnectionConfiguration.clientSettings` and `options`, `StandardLoggingConfiguration`) refuses every problem at once through `ConfigurationProblems` (`configuration-domain`), naming each setting without printing its value.

A configured root refuses any key under it that names none of its settings (`ConfigurationProblems.addUnknownKeys`), so a misspelt `PULSAR_OPERATION_TIMOUT` stops the start instead of silently leaving the timeout at its default. Pulsar's pass-through names under `<root>.configuration` are judged against the names Pulsar accepts. The check reads every environment variable and JVM property the process has, its inherited ones included, spelt in any case and with `.`, `_` or `-`. The risk is a variable under the same prefix set for something else: an environment carrying the official Postgres image's `POSTGRES_USER`, `POSTGRES_PASSWORD` or `POSTGRES_DB` (a shared `.env` file, a Compose service, a CI job) refuses to start a service whose SQL root is `postgres`. Keep such variables out of the service's environment, or give the configuration a root of its own.
