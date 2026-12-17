package sollecitom.libs.swissknife.service.http.domain

import sollecitom.libs.swissknife.service.domain.ServiceModule
import sollecitom.libs.swissknife.web.api.domain.endpoint.Endpoint

interface ServiceModuleWithHttpDrivingAdapter : ServiceModule {

    val httpEndpoints: Set<Endpoint>
}
