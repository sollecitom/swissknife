package sollecitom.libs.swissknife.pulsar.messaging.adapter

import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware

/**
 * A Pulsar consumer, which services add to the components their readiness derives from. It fails readiness, naming the cause, only for what no retry can fix: a missing topic,
 * scalable topics disabled on the broker, an authorisation failure, or a Pulsar client that can't give it what it needs. It stays ready for everything it retries, and says so
 * in [healthDetail]: a subscribe refused as busy or timed out, a decode being retried, an unclassified decode failure. Its check waits for each topic's first subscribe attempt to
 * have an outcome, so a check right after `start()` reports what the broker said: a service checks its consumers once its modules have started, bounded by its start-up timeout.
 */
interface ReadinessAwareMessageConsumer<out VALUE> : MessageConsumer<VALUE>, ReadinessAware {

    /** What this consumer is retrying or warning about now, one line each, for a health endpoint; empty when there's nothing to say. Lines quote nothing from outside unescaped. */
    val healthDetail: List<String>
}
