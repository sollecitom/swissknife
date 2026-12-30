package sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration

import org.apache.pulsar.client.api.v5.QueueConsumerBuilder
import org.apache.pulsar.client.api.v5.StreamConsumerBuilder
import org.apache.pulsar.client.api.v5.config.SubscriptionInitialPosition

/**
 * swissknife's ordered consumer defaults: a new subscription starts from the earliest message. The ordering today's Failover subscription gave is what a Stream consumer does on
 * a broker with one entry bucket per segment, and the adapter starts receiving only on `start()`, as a paused consumer did.
 */
fun <VALUE> StreamConsumerBuilder<VALUE>.defaultConsumerCustomization(): StreamConsumerBuilder<VALUE> = subscriptionInitialPosition(SubscriptionInitialPosition.EARLIEST)

/** swissknife's shared consumer defaults: a new subscription starts from the earliest message. */
fun <VALUE> QueueConsumerBuilder<VALUE>.defaultConsumerCustomization(): QueueConsumerBuilder<VALUE> = subscriptionInitialPosition(SubscriptionInitialPosition.EARLIEST)
