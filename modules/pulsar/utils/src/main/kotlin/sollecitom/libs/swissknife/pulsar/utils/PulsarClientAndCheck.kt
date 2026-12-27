package sollecitom.libs.swissknife.pulsar.utils

import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.PulsarClient
import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownScope
import sollecitom.libs.swissknife.pulsar.utils.readiness.PulsarReadinessCheck
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck

/** This client paired with a readiness check connecting through it. */
fun PulsarClient.withReadinessCheck(): ClientAndCheck<PulsarClient> = ClientAndCheck(this, PulsarReadinessCheck(this))

/**
 * Closes the paired client gracefully as a step of the shutdown in progress, logging under the name of [PulsarClient].
 * It's on the pair, not on [PulsarClient], because the client's own `shutdown()` member would win over an extension of the same name, and that one closes abruptly, logs nothing and throws.
 * It logs under the interface's name because the implementation's is relocated by Pulsar's shaded artifacts.
 */
context(shutdown: ShutdownScope)
suspend fun ClientAndCheck<PulsarClient>.shutdown() = shutdown.stopping(value, namedAfter = PulsarClient::class) { closeAsync().await() }
