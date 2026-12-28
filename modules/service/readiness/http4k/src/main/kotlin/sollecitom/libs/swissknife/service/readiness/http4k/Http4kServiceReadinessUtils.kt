package sollecitom.libs.swissknife.service.readiness.http4k

import kotlinx.coroutines.runBlocking
import kotlin.time.Duration
import org.http4k.k8s.health.Completed
import org.http4k.k8s.health.Composite
import org.http4k.k8s.health.Failed
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.ReadinessProbes
import sollecitom.libs.swissknife.readiness.domain.readinessProbes
import org.http4k.k8s.health.ReadinessCheck as Http4kReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResult as Http4KReadinessCheckResult

/** This component's readiness as an Http4k check named after [moduleName] and the component, counting as failed if it doesn't answer within [timeout]. The check keeps its probe, as [readinessProbes] does, so repeated requests join a check in flight. */
fun ReadinessAware.http4kReadinessCheckWithModuleName(moduleName: Name, timeout: Duration): Http4kReadinessCheck = Http4kReadinessCheckAdapter(component = this, moduleName = moduleName, timeout = timeout)

/** This component's readiness as an Http4k check, counting as failed if it doesn't answer within [timeout]. The check keeps its probe, as [readinessProbes] does, so repeated requests join a check in flight. */
fun ReadinessAware.http4kReadinessCheck(timeout: Duration): Http4kReadinessCheck = Http4kReadinessCheckAdapter(component = this, timeout = timeout)

/**
 * One Http4k check of these components at once, each as [readinessProbes] checks it: a check that throws, blocks its thread or doesn't answer within [timeout] fails on its own, without cancelling or holding up the others, and repeated requests join the checks in flight.
 * The whole check takes about one [timeout] at most however many components there are, and its result names each component with its own result.
 */
fun Iterable<ReadinessAware>.http4kReadinessCheckOfAll(timeout: Duration): Http4kReadinessCheck = readinessProbes(timeout).http4kReadinessCheck()

/** These probes as one Http4k check, whose result names each component with its own result. The probes stay the caller's to close. */
fun ReadinessProbes.http4kReadinessCheck(): Http4kReadinessCheck = ConcurrentHttp4kReadinessCheck(probes = this)

private class Http4kReadinessCheckAdapter(component: ReadinessAware, moduleName: Name? = null, timeout: Duration) : Http4kReadinessCheck {

    private val probes = listOf(component).readinessProbes(timeout)
    override val name: String = "${moduleName?.let { "${it.value} -> " } ?: ""}${component.readinessCheckName.value}"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { probes.check().values.single() }.asHttp4kReadinessResult(name)
}

private class ConcurrentHttp4kReadinessCheck(private val probes: ReadinessProbes) : Http4kReadinessCheck {

    override val name = "readiness checks"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { probes.check() }.map { (component, result) -> result.asHttp4kReadinessResult(component.readinessCheckName.value) }.let(::Composite)
}

private fun ReadinessCheckResult.asHttp4kReadinessResult(name: String): Http4KReadinessCheckResult = when (this) {
    is ReadinessCheckResult.Passed -> Completed(name)
    is ReadinessCheckResult.Failed -> Failed(name, reason)
}
