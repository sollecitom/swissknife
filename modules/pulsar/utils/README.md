# Pulsar Utils

Apache Pulsar client and admin client extension functions, schema compatibility handling, publisher error codes, a Pulsar-based readiness check, `ClientAndCheck.pulsarClient` creating a client and its readiness check from the environment, where a `PulsarClientConfiguration` (`pulsar-domain`) says, and `shutdown()` on that pair, closing the client gracefully and logging it. The shutdown is on the pair because `PulsarClient`'s own `shutdown()` member, which closes abruptly, would win over an extension on the client.
