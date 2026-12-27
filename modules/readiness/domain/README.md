# Readiness Domain

Readiness check abstractions: `ReadinessAware` interface with coroutine-based health checks, `checkReadiness()` on one component or on several at once, each check counting as failed once it runs past a timeout (`defaultReadinessTimeout` unless the caller passes one; services pass the configured startup and health bounds), so a check through a closed or hanging client reports not ready instead of hanging, `ReadinessCheckResult` (Passed/Failed), `RequiresConnection`, and `ClientAndCheck` for pairing clients with their readiness checks.
