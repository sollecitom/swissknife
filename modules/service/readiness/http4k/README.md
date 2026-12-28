# Service Readiness Http4k

Adapter bridging the `ReadinessAware` domain interface to Http4k's Kubernetes readiness check system, enabling readiness checks, one component's or several components', to be exposed as HTTP health endpoints. Each check keeps a group of the domain's `readinessProbes` with the timeout its caller gives, so repeated requests join a check in flight; `http4kReadinessCheckOfAll(timeout)` runs several components' checks at once as one check whose result names each, and `ReadinessProbes.http4kReadinessCheck()` does the same over probes the caller keeps and closes.
