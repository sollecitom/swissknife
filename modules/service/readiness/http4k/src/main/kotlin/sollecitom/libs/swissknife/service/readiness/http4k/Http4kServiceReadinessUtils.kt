package sollecitom.libs.swissknife.service.readiness.http4k

import kotlinx.coroutines.runBlocking
import org.http4k.k8s.health.Completed
import org.http4k.k8s.health.Composite
import org.http4k.k8s.health.Failed
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.ReadinessProbes
import org.http4k.k8s.health.ReadinessCheck as Http4kReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResult as Http4KReadinessCheckResult

/** These probes as one Http4k check, whose result names each component with its own result. The probes stay the caller's to close. */
fun ReadinessProbes.http4kReadinessCheck(): Http4kReadinessCheck = ConcurrentHttp4kReadinessCheck(probes = this)

private class ConcurrentHttp4kReadinessCheck(private val probes: ReadinessProbes) : Http4kReadinessCheck {

    override val name = "readiness checks"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { probes.check() }.map { it.result.asHttp4kReadinessResult(it.component.readinessCheckName.value) }.let(::Composite)
}

private fun ReadinessCheckResult.asHttp4kReadinessResult(name: String): Http4KReadinessCheckResult = when (this) {
    is ReadinessCheckResult.Passed -> Completed(name)
    is ReadinessCheckResult.Failed -> Failed(name, reason)
}
