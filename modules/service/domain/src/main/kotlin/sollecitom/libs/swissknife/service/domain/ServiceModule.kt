package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownScope
import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.lifecycle.shutdown
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.extensions.logger
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware

/** A named, startable/stoppable module within a service. */
interface ServiceModule : Startable, Stoppable {

    val name: Name

    /** The components of this module the service's readiness derives from, beside its driven adapters, such as a message consumer; none unless the module says so. */
    val readinessChecks: Set<ReadinessAware> get() = emptySet()

    companion object
}

/**
 * Starts these modules in order of name, logging each one once it has started.
 * The first failure to start stops the sequence and is thrown; the modules started before it stay started.
 */
suspend fun Iterable<ServiceModule>.start() = sortedBy { it.name.value }.forEach { module ->
    module.start()
    module.logger.info { "Started" }
}

/** Stops these modules as steps of [shutdown], in reverse order of name, each logged under its own name: one failing to stop doesn't keep the others from stopping. */
context(shutdown: ShutdownScope)
suspend fun Iterable<ServiceModule>.shutdown() = sortedByDescending { it.name.value }.forEach { module -> module.shutdown() }
