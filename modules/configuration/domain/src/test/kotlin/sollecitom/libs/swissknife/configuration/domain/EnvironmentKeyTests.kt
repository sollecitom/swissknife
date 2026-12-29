package sollecitom.libs.swissknife.configuration.domain

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

@TestInstance(PER_CLASS)
class EnvironmentKeyTests {

    private val size = EnvironmentKey.int().defaulted("pool.size", 10)
    private val bodySize = EnvironmentKey.sizeInBytes().required("body.size")

    @ParameterizedTest
    @MethodSource("sizesWithUnits")
    fun `reading a size with its unit`(case: TestArgument<Pair<String, Long>>) {

        val (text, bytes) = case.value
        val environment = Environment.from("BODY_SIZE" to text)

        val read = bodySize(environment)

        assertThat(read).isEqualTo(bytes)
    }

    private fun sizesWithUnits() = parameterizedTestArguments(
        "bytes" to ("2048B" to 2048L),
        "kibibytes" to ("512KiB" to 512L * 1024),
        "mebibytes" to ("1MiB" to 1024L * 1024),
        "gibibytes" to ("3GiB" to 3L * 1024 * 1024 * 1024),
    )

    @ParameterizedTest
    @MethodSource("unreadableSizes")
    fun `attempting to read a size that isn't a whole size with its unit`(text: TestArgument<String>) {

        val environment = Environment.from("BODY_SIZE" to text.value)

        val attempt = catchingFailures { bodySize(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "body.size"))
    }

    private fun unreadableSizes() = parameterizedTestArguments(
        "a bare number" to "1048576",
        "a fraction" to "1.5MiB",
        "a negative size" to "-1MiB",
        "a decimal unit" to "1MB",
        "too large to count in bytes" to "9007199254740992GiB",
        "more digits than a Long holds" to "99999999999999999999B",
    )

    @Test
    fun `reading a whole number`() {

        val environment = Environment.from("POOL_SIZE" to "4")

        val read = size(environment)

        assertThat(read).isEqualTo(4)
    }

    @Test
    fun `attempting to read a whole number written in words`() {

        val environment = Environment.from("POOL_SIZE" to "four")

        val attempt = catchingFailures { size(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "pool.size"))
    }

    @Test
    fun `attempting to read a required key the environment doesn't set`() {

        val required = EnvironmentKey.int().required("pool.size")

        val attempt = catchingFailures { required(Environment.EMPTY) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(MissingValue(setting = "pool.size"))
    }

    @Test
    fun `asking whether a key the environment gives a value is set`() {

        val environment = Environment.from("POOL_SIZE" to "4")

        val isSet = size.isSetIn(environment)

        assertThat(isSet).isTrue()
    }

    @Test
    fun `asking whether a key left to its default is set`() {

        val isSet = size.isSetIn(Environment.EMPTY)

        assertThat(isSet).isFalse()
    }
}
