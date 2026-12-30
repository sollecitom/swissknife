package sollecitom.libs.swissknife.pulsar.messaging.adapter

import org.apache.pulsar.client.api.v5.PulsarClient
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.messageSizeLimit

/*
 * This client's message size limit, L: the most a producer writes, and what a consumer's memory bound assumes. Refuses a client built without one, which only a client built
 * some other way than PulsarClientConfiguration.newClient can be; throws PulsarClientUnsupported if the limit can't be read from the Pulsar client in use.
 */
internal fun PulsarClient.requiredMessageSizeLimit(): Long = when (val reached = messageSizeLimit()) {
    is Reached.Applied -> requireNotNull(reached.value) { "This Pulsar client has no message size limit, which its producers keep to and its consumers' memory bound assumes: build it with PulsarClientConfiguration.newClient, or set maxMessageUncompressedSize" }
    is Reached.Refused -> throw PulsarClientUnsupported("read its message size limit", reached.cause)
}
