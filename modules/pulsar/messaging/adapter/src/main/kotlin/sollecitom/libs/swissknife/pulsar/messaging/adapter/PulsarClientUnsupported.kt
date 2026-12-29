package sollecitom.libs.swissknife.pulsar.messaging.adapter

/**
 * The Pulsar client in use doesn't let this adapter do what it needs: [need] names what, and the [cause] says why. Pulsar's v5 API lacks a few things this adapter relies on, which
 * it reaches through Pulsar's internals; only a Pulsar build other than the one swissknife was built against can refuse them, and the no-broker contract test makes that a build
 * failure first. A consumer meeting it doesn't start, or closes and fails readiness; a producer meeting it fails the call. It's never retried.
 */
class PulsarClientUnsupported(val need: String, cause: Throwable) : RuntimeException("The Pulsar client in use doesn't let this adapter $need: $cause", cause)
