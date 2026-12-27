package sollecitom.libs.swissknife.core.domain.lifecycle

/** Manages its components' lifecycles: how a service stops them, what it logs, and what a failure does. A service supplies one, typically by delegation: `LifecycleManager by LifecycleManager.standard`. */
interface LifecycleManager {

    /**
     * Runs [steps] without cancellation, so a shutdown that has started completes even if its caller is cancelled; a step that hangs therefore hangs the shutdown.
     * Every step runs, each logged as stopping, stopped or failed to stop under its component's name.
     * If any step failed, throws a [ShutdownFailedException] once at the end, naming every component that failed and carrying each failure.
     * If [steps] itself throws, that exception propagates, carrying the failures of the steps before it.
     */
    suspend fun stopAll(steps: suspend ShutdownScope.() -> Unit)

    companion object
}
