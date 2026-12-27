package sollecitom.libs.swissknife.configuration.domain

import assertk.assertThat
import assertk.assertions.isSuccess
import assertk.assertions.messageContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class ConfigurationProblemsTests {

    private val timeout = EnvironmentKey.duration().required("client.timeout")
    private val url = EnvironmentKey.javaURI().required("client.url")

    @Test
    fun `keys naming the settings under the root are known however they are spelled`() {

        val environment = Environment.from("CLIENT_TIMEOUT" to "5s", "client.url" to "http://localhost", "client.options.anything" to "x", "other.setting" to "y")

        val reading = runCatching { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout, url), nestedRoots = setOf("client.options")) }.refuseIfAny() }

        assertThat(reading).isSuccess()
    }

    @Test
    fun `every key under the root that names no setting is refused at once`() {

        val environment = Environment.from("CLIENT_TIMOUT" to "5s", "client.uri" to "http://localhost")

        val reading = runCatching { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout, url)) }.refuseIfAny() }

        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'client-timout' names no setting under 'client'; the settings there are client.timeout, client.url")
        assertThat(reading).failedThrowing<IllegalArgumentException>().messageContains("'client-uri' names no setting under 'client'")
    }
}
