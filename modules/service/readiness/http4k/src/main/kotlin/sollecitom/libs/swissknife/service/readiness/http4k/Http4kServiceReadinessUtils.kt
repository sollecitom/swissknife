package sollecitom.libs.swissknife.service.readiness.http4k

import kotlinx.coroutines.runBlocking
import kotlin.time.Duration
import org.http4k.k8s.health.Completed
import org.http4k.k8s.health.Failed
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import sollecitom.libs.swissknife.readiness.domain.defaultReadinessTimeout
import org.http4k.k8s.health.ReadinessCheck as Http4kReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResult as Http4KReadinessCheckResult

fun ReadinessAware.http4kReadinessCheckWithModuleName(moduleName: Name, timeout: Duration = defaultReadinessTimeout): Http4kReadinessCheck = Http4kReadinessCheckAdapter(adapter = this, moduleName = moduleName, timeout = timeout)

val ReadinessAware.http4kReadinessCheck: Http4kReadinessCheck get() = Http4kReadinessCheckAdapter(adapter = this)

/** One Http4k readiness check for each of these components, each counting as failed if it doesn't answer within [timeout]. */
fun Iterable<ReadinessAware>.http4kReadinessChecks(timeout: Duration): Set<Http4kReadinessCheck> = map { Http4kReadinessCheckAdapter(adapter = it, timeout = timeout) }.toSet()

private class Http4kReadinessCheckAdapter(private val adapter: ReadinessAware, moduleName: Name? = null, private val timeout: Duration = defaultReadinessTimeout) : Http4kReadinessCheck {

    override val name: String = "${moduleName?.let { "${it.value} -> " } ?: ""}${adapter.readinessCheckName.value}"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { adapter.checkReadiness(timeout) }.asHttp4kReadinessResult(name)
}

private fun ReadinessCheckResult.asHttp4kReadinessResult(name: String): Http4KReadinessCheckResult = when (this) {
    is ReadinessCheckResult.Passed -> Completed(name)
    is ReadinessCheckResult.Failed -> Failed(name, reason)
}