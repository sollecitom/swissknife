# Service Readiness Http4k

Adapter bridging the `ReadinessAware` domain interface to Http4k's Kubernetes readiness check system, enabling readiness checks, one component's or several components', to be exposed as HTTP health endpoints. Each check runs through the domain's `checkReadiness`, with its timeout; several components' checks take theirs explicitly (`http4kReadinessChecks(timeout)`).
