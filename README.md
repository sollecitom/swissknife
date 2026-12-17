# Swissknife

A collection of modular general-purpose libraries. Nothing specific to a company should appear here.

### Protected value compatibility

The AES-GCM factory now authenticates the field name and typed owner in a versioned binding. The reader also handles the earlier owner-only format. Upgrade readers before producing the new format. Older readers cannot authenticate new values. For existing data, the original field name cannot be authenticated retroactively. Validate it against a trusted source before re-encrypting.

### Configuration and service modules

Declare `configuration-domain` for `Environment`, typed keys and named sections. Consumers can read `EnvironmentKey.servicePort(environment)`, use optional keys and defaults, or define a `KeyType` with a conversion function. Conversion errors name the property without printing its value. Tests can use `Environment.from("service.port" to "8080")`.

A starter declares `configuration-http4k` as an implementation dependency and calls `StandardEnvironment()`. Earlier YAML files take priority over later ones, then JVM properties, OS variables and defaults. The old `configuration-utils` imports move to `sollecitom.libs.swissknife.configuration.domain` and `sollecitom.libs.swissknife.configuration.http4k`.

Use `service-domain` for lifecycle and identity. A module serving HTTP endpoints also declares `service-http-domain` and imports `sollecitom.libs.swissknife.service.http.domain.ServiceModuleWithHttpDrivingAdapter`.
