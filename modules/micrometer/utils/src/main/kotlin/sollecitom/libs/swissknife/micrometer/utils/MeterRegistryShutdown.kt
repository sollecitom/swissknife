package sollecitom.libs.swissknife.micrometer.utils

import io.micrometer.core.instrument.MeterRegistry
import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownScope

/**
 * Closes this registry as a step of the shutdown in progress, logging under the name of [MeterRegistry].
 * It logs under the type's name because a registry's own class is often anonymous, made to add behaviour to a registry on creation.
 */
context(shutdown: ShutdownScope)
suspend fun MeterRegistry.shutdown() = shutdown.stopping(this, namedAfter = MeterRegistry::class) { close() }
