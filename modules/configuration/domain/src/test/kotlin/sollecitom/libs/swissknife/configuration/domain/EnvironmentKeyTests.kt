package sollecitom.libs.swissknife.configuration.domain

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.MissingValue
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class EnvironmentKeyTests {

    private val size = EnvironmentKey.int().defaulted("pool.size", 10)

    @Test
    fun `reading a whole number`() {

        val environment = Environment.from("POOL_SIZE" to "4")

        val read = size(environment)

        assertThat(read).isEqualTo(4)
    }

    @Test
    fun `attempting to read a whole number written in words`() {

        val environment = Environment.from("POOL_SIZE" to "four")

        val attempt = runCatching { size(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "pool.size"))
    }

    @Test
    fun `attempting to read a required key the environment doesn't set`() {

        val required = EnvironmentKey.int().required("pool.size")

        val attempt = runCatching { required(Environment.EMPTY) }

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
