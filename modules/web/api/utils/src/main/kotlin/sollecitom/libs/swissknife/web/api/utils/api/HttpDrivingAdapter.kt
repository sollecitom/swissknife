package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.ddd.domain.hexagonal.DrivingAdapter
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import org.http4k.core.HttpHandler
import sollecitom.libs.swissknife.configuration.domain.Key

/** A driving adapter that exposes a hexagonal port over HTTP. */
interface HttpDrivingAdapter : DrivingAdapter.WithPortBinding, HttpHandler {

    data class Configuration(val requestedPort: RequestedPort) {

        companion object {
            val requestedPortKey = EnvironmentKey.servicePort

            fun from(environment: Environment, key: Key<RequestedPort> = requestedPortKey) = Configuration(requestedPort = key(environment))
        }
    }

    companion object
}