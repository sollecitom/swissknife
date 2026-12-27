package sollecitom.libs.swissknife.configuration.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class EnvironmentKeyTests {

    private val size = EnvironmentKey.int().defaulted("pool.size", 10)

    @Test
    fun `reading a whole number`() {

        val environment = Environment.from("POOL_SIZE" to "4")

        assertThat(size(environment)).isEqualTo(4)
    }

    @Test
    fun `reading a value that isn't a whole number`() {

        val environment = Environment.from("POOL_SIZE" to "four")

        assertThat(runCatching { size(environment) }).failedThrowing<IllegalArgumentException>().messageContains("pool.size")
    }

    @Test
    fun `a key the environment gives a value is set in it`() {

        val environment = Environment.from("POOL_SIZE" to "4")

        assertThat(size.isSetIn(environment)).isTrue()
    }

    @Test
    fun `a key left to its default isn't set in the environment`() {

        assertThat(size.isSetIn(Environment.EMPTY)).isFalse()
    }
}
