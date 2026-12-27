package sollecitom.libs.swissknife.service.http.domain

import sollecitom.libs.swissknife.openapi.provider.provider.OpenApiLocationProvider
import sollecitom.libs.swissknife.service.domain.ModuleHost
import sollecitom.libs.swissknife.service.domain.ServiceModule
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint
import sollecitom.libs.swissknife.web.openapi.utils.OpenApiEndpoint

/** The HTTP endpoints of those of these modules that serve HTTP. */
val Iterable<ServiceModule>.httpEndpoints: Set<Endpoint> get() = filterIsInstance<ServiceModuleWithHttpDrivingAdapter>().flatMap { it.httpEndpoints }.toSet()

/** The HTTP endpoints of this service's modules, and the endpoint serving its OpenAPI definition. */
context(openApi: OpenApiLocationProvider)
val ModuleHost.httpEndpoints: Set<Endpoint> get() = modules.httpEndpoints + OpenApiEndpoint(openApi.openApiLocation)
