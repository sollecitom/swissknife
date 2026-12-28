# Web API Utils

HTTP API utilities built on Http4k: `HttpApi`, `HttpDrivingAdapter`, health endpoint (running its readiness checks at once, each bounded by `health.readiness.timeout`, default `5s`, so a readiness request takes about that long at most, with at most one check in flight per component, which stopping the adapter cancels), Prometheus metrics, invocation context filter, content negotiation, error handling, request extensions, and standard HTTP header name definitions.

A server on a random port binds without address reuse, so on macOS the kernel never hands it a port another process listens on at loopback, which would answer its callers at `localhost` instead.
