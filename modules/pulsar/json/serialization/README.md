# Pulsar JSON Serialization

Pulsar schemas for a JSON serde, carrying the JSON as UTF-8 under Pulsar's `STRING` schema. `asPulsarSchema()` is the schema for the Pulsar client in use today. The `v5` package holds the one for Pulsar's v5 client, which the messaging adapter moves to: before sending, it parses its own bytes as strictly as consumers do and refuses JSON they wouldn't hand over.
