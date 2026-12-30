package sollecitom.libs.swissknife.web.api.utils.api

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.k8s.health.DefaultReadinessCheckResultRenderer
import org.http4k.k8s.health.Health
import org.http4k.k8s.health.ReadinessCheck
import org.http4k.k8s.health.ReadinessCheckResultRenderer
import org.http4k.routing.bind
import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.core.utils.TimeGenerator
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint

/** Creates the main [HttpApi] for the given endpoints with request/response filters, refusing request bodies over [maximumRequestBodySize] bytes, and handing a fatal failure while serving a request to [halter]. Requires [HttpApiDefinition] and [TimeGenerator] in context. */
context(definition: HttpApiDefinition, time: TimeGenerator)
fun mainHttpApi(endpoints: Set<Endpoint>, requestedPort: RequestedPort, maximumRequestBodySize: Long, halter: ProcessHalter, requestFilter: Filter, responseFilter: Filter) = HttpApi(endpoints, requestedPort, maximumRequestBodySize, halter, requestFilter, responseFilter)

/** Creates an [HttpApi] serving health checks and Prometheus metrics, handing a fatal failure while serving a request to [halter]. */
fun healthHttpApi(requestedPort: RequestedPort, meterRegistry: PrometheusMeterRegistry, halter: ProcessHalter, checks: Set<ReadinessCheck> = emptySet(), renderer: ReadinessCheckResultRenderer = DefaultReadinessCheckResultRenderer) = HttpApi(standardHealthApp(meterRegistry, checks, renderer), requestedPort, halter)

/** Creates an [HttpHandler] that serves k8s health/readiness endpoints and a Prometheus scrape endpoint. */
fun standardHealthApp(meterRegistry: PrometheusMeterRegistry, checks: Set<ReadinessCheck> = emptySet(), renderer: ReadinessCheckResultRenderer = DefaultReadinessCheckResultRenderer): HttpHandler = Health(checks = checks.toList(), renderer = renderer, extraRoutes = arrayOf(PrometheusMetrics.PATH bind GET to PrometheusMetrics(meterRegistry = meterRegistry)))