package sollecitom.libs.swissknife.core.domain.lifecycle

import kotlin.reflect.KClass

/** The steps of one shutdown, as run by [LifecycleManager.stopAll]. Components stop through it with their `shutdown()` extensions, which take it as a context parameter. */
interface ShutdownScope {

    /**
     * Stops [component] with [stop], logging under the name of [namedAfter], which defaults to the component's class.
     * A failure is logged and recorded for the end of the shutdown, so the steps after it still run.
     * Cancellation of the coroutine running this step propagates; a cancellation exception [stop] throws on its own, such as a timeout expiring inside it, is a failure like any other.
     */
    suspend fun <COMPONENT : Any> stopping(component: COMPONENT, namedAfter: KClass<*> = component::class, stop: suspend COMPONENT.() -> Unit)

    companion object
}
