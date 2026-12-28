# Service Readiness Http4k

Adapter bridging the `ReadinessAware` domain interface to Http4k's Kubernetes readiness check system, enabling readiness checks, one component's or several components', to be exposed as HTTP health endpoints. `ReadinessProbes.http4kReadinessCheck()` turns a group of the domain's `readinessProbes` into one check, running the components' checks at once and naming each with its own result; repeated requests join the checks in flight, and the probes stay the caller's to keep and close.
