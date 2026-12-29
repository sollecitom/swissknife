package sollecitom.libs.swissknife.web.api.utils.api

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class HttpDrivingAdapterConfigurationTests {

    @Test
    fun `reading a maximum request body size`() {

        val environment = Environment.from(EnvironmentKey.servicePort.name to PORT, EnvironmentKey.requestBodyMaxSize.name to "2KiB")

        val configuration = HttpDrivingAdapter.Configuration.from(environment)

        assertThat(configuration.maximumRequestBodySize).isEqualTo(2048L)
    }

    @Test
    fun `attempting to read a configuration with an invalid port and a request body size without its unit`() {

        val environment = Environment.from(EnvironmentKey.servicePort.name to "eighty", EnvironmentKey.requestBodyMaxSize.name to "1048576")

        val attempt = catchingFailures { HttpDrivingAdapter.Configuration.from(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            InvalidValue(setting = "service.port"),
            InvalidValue(setting = "request.body.max.size"),
        )
    }

    @Test
    fun `attempting to read a request body size too large to buffer`() {

        val environment = Environment.from(EnvironmentKey.servicePort.name to PORT, EnvironmentKey.requestBodyMaxSize.name to "2GiB")

        val attempt = catchingFailures { HttpDrivingAdapter.Configuration.from(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "request.body.max.size", value = "${2L * 1024 * 1024 * 1024}", accepts = "at least ${acceptedRequestBodySizes.start} and at most ${acceptedRequestBodySizes.endInclusive}"))
    }

    private companion object {
        const val PORT = "8080"
    }
}
