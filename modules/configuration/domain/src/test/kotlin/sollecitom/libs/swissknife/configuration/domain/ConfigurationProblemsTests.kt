package sollecitom.libs.swissknife.configuration.domain

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isSuccess
import assertk.assertions.messageContains
import assertk.assertions.prop
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogsOf
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.Properties
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class ConfigurationProblemsTests {

    private val timeout = EnvironmentKey.duration().required("client.timeout")
    private val url = EnvironmentKey.javaURI().required("client.url")

    @Nested
    @TestInstance(PER_CLASS)
    inner class UnknownKeysUnderARoot {

        @Test
        fun `attempting to read keys that each name a setting under the root, spelt in different ways`() {

            val environment = Environment.from("CLIENT_TIMEOUT" to "5s", "client.url" to "http://localhost", "client.options.anything" to "x", "other.setting" to "y")

            val attempt = runCatching { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout, url), unknownKeys = UnknownKeys.Refuse, nestedRoots = setOf("client.options")) }.reportAndRefuseIfAny() }

            assertThat(attempt).isSuccess()
        }

        @Test
        fun `attempting to read misspelt keys under a root that refuses unknown keys`() {

            val environment = Environment.from("CLIENT_TIMOUT" to "5s", "client.uri" to "http://localhost")

            val attempt = runCatching { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout, url), unknownKeys = UnknownKeys.Refuse) }.reportAndRefuseIfAny() }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(UnknownSetting(key = "client-timout", root = "client"), UnknownSetting(key = "client-uri", root = "client"))
        }

        @Test
        fun `reading a misspelt key given as a JVM property under a root that reports unknown keys`() {

            val properties = Properties().apply { setProperty("client.timout", "5s") }
            val environment = Environment.from(properties, variables = emptyMap())
            val problems = ConfigurationProblems()

            val (attempt, logs) = withCapturedLogsOf(problems) { runCatching { problems.apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout, url), unknownKeys = UnknownKeys.Report) }.reportAndRefuseIfAny() } }

            assertThat(attempt).isSuccess()
            assertThat(logs).hasMessagesContaining("client-timout")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class PropertiesUnderARoot {

        private val knownNames = setOf("operationTimeoutMs", "statsIntervalSeconds")

        @Test
        fun `reading properties under the root by their known names, spelt in different ways`() {

            val environment = Environment.from("client.options.operationTimeoutMs" to "5000", "CLIENT_OPTIONS_STATS_INTERVAL_SECONDS" to "7", "client.other.operationTimeoutMs" to "1")

            val properties = ConfigurationProblems().propertiesUnderRoot(environment, root = "client.options", knownNames = knownNames)

            assertThat(properties).isEqualTo(mapOf("operationTimeoutMs" to "5000", "statsIntervalSeconds" to "7"))
        }

        @Test
        fun `attempting to read a property under the root that matches no known name`() {

            val environment = Environment.from("client.options.operationTimeoutMillis" to "5000")
            val problems = ConfigurationProblems()

            val attempt = runCatching { problems.propertiesUnderRoot(environment, root = "client.options", knownNames = knownNames).also { problems.reportAndRefuseIfAny() } }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(UnknownSetting(key = "client-options-operationtimeoutmillis", root = "client.options"))
        }

        @Test
        fun `attempting to read with known names that can't be told apart`() {

            val attempt = runCatching { ConfigurationProblems().propertiesUnderRoot(Environment.EMPTY, root = "client.options", knownNames = setOf("useTls", "use_tls")) }

            assertThat(attempt).failedThrowing<IllegalArgumentException>().messageContains("[useTls, use_tls]")
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Bounds {

        @Test
        fun `attempting to read a duration outside the accepted range`() {

            val environment = Environment.from("CLIENT_TIMEOUT" to "0s")
            val problems = ConfigurationProblems()

            val attempt = runCatching { problems.within(timeout, environment, accepted = 1.seconds..10.seconds).also { problems.reportAndRefuseIfAny() } }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "client.timeout", value = "0s", accepts = "at least 1s and at most 10s"))
        }

        @Test
        fun `attempting to read a duration that isn't positive`() {

            val environment = Environment.from("CLIENT_TIMEOUT" to "-1s")
            val problems = ConfigurationProblems()

            val attempt = runCatching { problems.positive(timeout, environment).also { problems.reportAndRefuseIfAny() } }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "client.timeout", value = "-1s", accepts = "positive"))
        }
    }
}
