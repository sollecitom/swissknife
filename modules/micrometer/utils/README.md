# Micrometer Utils

Micrometer helpers that aren't tied to a metrics backend: `MeterRegistry.shutdown()`, closing a registry as part of a service's shutdown, logging that it's stopping, then that it stopped or failed to stop, under the name of `MeterRegistry`.
