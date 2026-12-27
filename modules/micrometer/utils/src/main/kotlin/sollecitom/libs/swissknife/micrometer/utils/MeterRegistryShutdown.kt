package sollecitom.libs.swissknife.micrometer.utils

import io.micrometer.core.instrument.MeterRegistry
import sollecitom.libs.swissknife.core.domain.lifecycle.logShutdown
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory

/**
 * Closes this registry, logging under the name of [MeterRegistry] that it's stopping, then that it stopped or failed to stop. A failure is logged and swallowed; cancellation is rethrown.
 * It logs under the type's name because a registry's own class is often anonymous, made to add behaviour to a registry on creation.
 */
suspend fun MeterRegistry.shutdown() = JvmLoggerFactory.logger(MeterRegistry::class.java.name).logShutdown { close() }
