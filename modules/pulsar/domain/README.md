# Pulsar Domain

Pulsar client configuration without the Pulsar client: `PulsarClientConfiguration`, saying where a client's broker URL and Pulsar's own client settings sit in the environment, with the default settings, and `PulsarClientSettings`, the names of the settings Pulsar accepts. A configuration module can declare where a client is configured without depending on the client; `pulsar-utils` creates the client from it.
