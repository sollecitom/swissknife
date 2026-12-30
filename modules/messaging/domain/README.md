# Messaging Domain

Technology-agnostic messaging abstractions: `Message`, `ReceivedMessage`, `OutboundMessage`, `MessageProducer`, `MessageConsumer`, `MessagePublisher`, `MessageConnector`, `MessageSource`, `MessageConverter`, topic modeling (with tenant isolation), partition assignment tracking, and event processing utilities. A `MessageConsumer` is ordered per partition and at least once, and acknowledging a received message can acknowledge every message received before it from the same topic, so acknowledge a message only once you're done with every earlier one.
