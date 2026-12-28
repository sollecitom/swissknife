package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.ddd.domain.hexagonal.DrivingAdapter
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import org.http4k.core.HttpHandler
import sollecitom.libs.swissknife.configuration.domain.Key

/** A driving adapter that exposes a hexagonal port over HTTP. */
interface HttpDrivingAdapter : DrivingAdapter.WithPortBinding, HttpHandler {

    /** Where the adapter listens, and the largest request body, in bytes, it reads, which must be within [acceptedRequestBodySizes]. */
    data class Configuration(val requestedPort: RequestedPort, val maximumRequestBodySize: Long) {

        init {
            requireAcceptedRequestBodySize(maximumRequestBodySize)
        }

        companion object {
            val requestedPortKey = EnvironmentKey.servicePort

            /** The configuration [environment] sets, refusing every problem at once: a missing or invalid port, and a request body size that isn't a whole size with its unit or falls outside [acceptedRequestBodySizes]. */
            fun from(environment: Environment, key: Key<RequestedPort> = requestedPortKey): Configuration {

                val problems = ConfigurationProblems()
                val requestedPort = problems.collecting { key(environment) }
                val maximumRequestBodySize = problems.within(EnvironmentKey.requestBodyMaxSize, environment, accepted = acceptedRequestBodySizes)
                problems.reportAndRefuseIfAny()
                return Configuration(requestedPort = requestedPort!!, maximumRequestBodySize = maximumRequestBodySize!!)
            }
        }
    }

    companion object
}

/** The largest request body, in bytes, the service's HTTP endpoints read unless configured otherwise. No request schema bounds its strings or arrays, so this limit is the only bound on a request's size. */
const val DEFAULT_MAXIMUM_REQUEST_BODY_SIZE: Long = 1024 * 1024

/** The request body sizes the limit accepts, in bytes: at least one, and few enough that the limit and the one byte read past it, to tell a body over it, fit in one array. */
val acceptedRequestBodySizes: ClosedRange<Long> = 1L..(Int.MAX_VALUE - 9).toLong()

/** Refuses a request body size limit outside [acceptedRequestBodySizes] with an [IllegalArgumentException] that says the range. */
internal fun requireAcceptedRequestBodySize(maximumSize: Long) = require(maximumSize in acceptedRequestBodySizes) { "the request body size limit must be at least ${acceptedRequestBodySizes.start} and at most ${acceptedRequestBodySizes.endInclusive} bytes, but was $maximumSize" }

/**
 * The largest request body the service's HTTP endpoints read, with its unit, such as `1MiB`.
 * A request with a larger body is answered 413 before any handler reads it, and one whose body can't be read whole 400, or 408 when it stopped arriving. These answers come before the service's request filter, so it doesn't log or time them; its response filter still sees them. The limit bounds each request, not all of them together.
 */
val EnvironmentKey.requestBodyMaxSize: Key<Long> get() = requestBodyMaxSizeKey

private val requestBodyMaxSizeKey = EnvironmentKey.sizeInBytes().defaulted("request.body.max.size", DEFAULT_MAXIMUM_REQUEST_BODY_SIZE)
