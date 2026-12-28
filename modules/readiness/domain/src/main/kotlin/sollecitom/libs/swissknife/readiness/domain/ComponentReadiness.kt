package sollecitom.libs.swissknife.readiness.domain

/** One component's readiness, as a [ReadinessProbes] check gives it. */
class ComponentReadiness internal constructor(val component: ReadinessAware, val result: ReadinessCheckResult) {

    override fun toString() = when (result) {
        is ReadinessCheckResult.Passed -> "'${component.readinessCheckName.value}' is ready"
        is ReadinessCheckResult.Failed -> "'${component.readinessCheckName.value}' isn't ready: ${result.reason}"
    }

    companion object
}
