package sollecitom.libs.swissknife.service.readiness.http4k

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration
import org.http4k.k8s.health.Completed
import org.http4k.k8s.health.Composite
import org.http4k.k8s.health.Failed
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.readiness.domain.checkReadiness
import org.http4k.k8s.health.ReadinessCheck as Http4kReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResult as Http4KReadinessCheckResult

/** This component's readiness as an Http4k check named after [moduleName] and the component, counting as failed if it doesn't answer within [timeout]. */
fun ReadinessAware.http4kReadinessCheckWithModuleName(moduleName: Name, timeout: Duration): Http4kReadinessCheck = Http4kReadinessCheckAdapter(adapter = this, moduleName = moduleName, timeout = timeout)

/** This component's readiness as an Http4k check, counting as failed if it doesn't answer within [timeout]. */
fun ReadinessAware.http4kReadinessCheck(timeout: Duration): Http4kReadinessCheck = Http4kReadinessCheckAdapter(adapter = this, timeout = timeout)

/**
 * One Http4k check running these components' checks at once on `Dispatchers.IO`, each as `checkReadiness` does: a check that throws, blocks its thread or doesn't answer within [timeout] fails on its own, without cancelling or holding up the others.
 * The whole check takes about one [timeout] at most however many components there are, and its result names each component with its own result.
 */
fun Iterable<ReadinessAware>.http4kReadinessCheckOfAll(timeout: Duration): Http4kReadinessCheck = ConcurrentHttp4kReadinessCheck(components = toList(), timeout = timeout)

private class Http4kReadinessCheckAdapter(private val adapter: ReadinessAware, moduleName: Name? = null, private val timeout: Duration) : Http4kReadinessCheck {

    override val name: String = "${moduleName?.let { "${it.value} -> " } ?: ""}${adapter.readinessCheckName.value}"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { adapter.checkReadiness(timeout) }.asHttp4kReadinessResult(name)
}

private class ConcurrentHttp4kReadinessCheck(private val components: List<ReadinessAware>, private val timeout: Duration) : Http4kReadinessCheck {

    override val name = "readiness checks"

    override fun invoke(): Http4KReadinessCheckResult = runBlocking { checkEach() }.let(::Composite)

    private suspend fun checkEach() = coroutineScope { components.map { component -> async { component.checkReadiness(timeout).asHttp4kReadinessResult(component.readinessCheckName.value) } }.awaitAll() }
}

private fun ReadinessCheckResult.asHttp4kReadinessResult(name: String): Http4KReadinessCheckResult = when (this) {
    is ReadinessCheckResult.Passed -> Completed(name)
    is ReadinessCheckResult.Failed -> Failed(name, reason)
}
