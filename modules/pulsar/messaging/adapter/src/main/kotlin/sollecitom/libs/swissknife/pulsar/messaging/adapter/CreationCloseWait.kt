package sollecitom.libs.swissknife.pulsar.messaging.adapter

import org.apache.pulsar.client.api.v5.PulsarClient
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.operationTimeout
import kotlin.time.Duration

/*
 * How long a consumer's or producer's stop() waits for what a creation still in flight makes to be closed: this client's operation timeout, its own limit for one broker
 * operation. It's chosen here alone, for every consumer and producer. Throws PulsarClientUnsupported if the timeout can't be read from the Pulsar client in use.
 */
internal fun PulsarClient.creationCloseWait(): Duration = when (val reached = operationTimeout()) {
    is Reached.Applied -> reached.value
    is Reached.Refused -> throw PulsarClientUnsupported("read its operation timeout", reached.cause)
}
