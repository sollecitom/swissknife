# Swissknife

A collection of modular general-purpose libraries. Nothing specific to a company should appear here.

### Protected value compatibility

The AES-GCM factory now authenticates the field name and typed owner in a versioned binding. The reader also handles the earlier owner-only format. Upgrade readers before producing the new format. Older readers cannot authenticate new values. For existing data, the original field name cannot be authenticated retroactively. Validate it against a trusted source before re-encrypting.

### Configuration and service modules

Declare `configuration-domain` for `Environment`, typed keys and named sections. Consumers can read `EnvironmentKey.servicePort(environment)`, use optional keys and defaults, or define a `KeyType` with a conversion function. Conversion errors name the property without printing its value. Tests can use `Environment.from("service.port" to "8080")`.

A starter declares `configuration-http4k` as an implementation dependency and calls `StandardEnvironment()`. Earlier YAML files take priority over later ones, then JVM properties, OS variables and defaults. The old `configuration-utils` imports move to `sollecitom.libs.swissknife.configuration.domain` and `sollecitom.libs.swissknife.configuration.http4k`.

Use `service-domain` for lifecycle and identity. A module serving HTTP endpoints also declares `service-http-domain` and imports `sollecitom.libs.swissknife.service.http.domain.ServiceModuleWithHttpDrivingAdapter`.

A service made of modules is a `ModuleHost` (a `WebService` is one): module factories extend `ModuleHost`, and the service starts its modules with `modules.start()` and stops them with `modules.shutdown()`. `httpEndpoints` on the host gathers the modules' HTTP endpoints and the OpenAPI endpoint. Every lifecycle component stops with `shutdown()`, which logs stopping, stopped or failed to stop under the component's own class name, the same logger its own `companion object : Loggable()` uses, and never throws except for cancellation. Clients held with their readiness check (`ClientAndCheck<PulsarClient>`, `ClientAndCheck<DatabaseClient>`) and a `MeterRegistry` (`micrometer-utils`) have the same `shutdown()`, logging under their type's name. Call it on the Pulsar pair, never on `PulsarClient` itself: the client's own `shutdown()` member closes abruptly, logs nothing and can throw. Wrap a service's `stop()` in `nonCancellable { }` so shutdown completes. Lifecycle types (`Startable`, `Stoppable` and what extends them) carry no logger of their own: a component logs through its companion object, and shared library code reaches a component's logger through `logger-extensions`, which only that code depends on.

Driven adapters' clients come from the environment: `ClientAndCheck.pulsarClient(environment, configuration)` and `ClientAndCheck.postgresClient(environment, configuration)`, each with a builder customizer applied last. A service declares where each client is configured once, as a `PulsarClientConfiguration` (`pulsar-domain`, which doesn't bring the Pulsar client) or a `SqlConnectionConfiguration` (`sql-domain`), and passes it to the factory and to anything else that needs its keys. A set of them gives the health adapter's checks (`http4kReadinessChecks`, for `HealthHttpDrivingAdapter.create`) and the startup check (`checkReadiness()`). `ProcessHalter.fromEnvironment(environment)` reads its grace period from `shutdown.grace.period` (for example `30s`).
