package sollecitom.libs.swissknife.pulsar.utils

/**
 * A Pulsar schema of ours couldn't encode a value, with what stopped it as the [cause]: the serde failed, or the value is one our consumers wouldn't hand over.
 * The schemas throw it from `encode`, and the producer adapter finds it in a send failure's causes and refuses the message as one it can't encode, never published.
 * It's ours, not Pulsar's, so the schemas' contract carries no Pulsar client type.
 */
class ValueEncodingFailed(cause: Throwable) : RuntimeException("A value couldn't be encoded for Pulsar", cause)
