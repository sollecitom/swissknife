# Pulsar JSON Serialization

The Pulsar v5 schema for a JSON serde, carrying the JSON as UTF-8 under Pulsar's `STRING` schema. Before sending, it encodes the JSON as strict UTF-8 and parses its own bytes as strictly as consumers do, refusing, as `ValueEncodingFailed` (`pulsar-utils`), JSON they wouldn't hand over.
