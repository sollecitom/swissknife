# Web API Utils

HTTP API utilities built on Http4k: `HttpApi`, `HttpDrivingAdapter`, health endpoint (running its readiness checks at once, each bounded by `health.readiness.timeout`, default `5s`, so a readiness request takes about that long at most), Prometheus metrics, invocation context filter, content negotiation, error handling, request extensions, and standard HTTP header name definitions.
