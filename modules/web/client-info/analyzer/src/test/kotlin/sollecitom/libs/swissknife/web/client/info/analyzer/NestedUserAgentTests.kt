package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isTrue
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

// A User-Agent comes from the client, so its nesting is the client's to choose: analysing the deepest one a request can carry neither throws nor overflows the smallest stack a service runs with.
@TestInstance(PER_CLASS)
class NestedUserAgentTests {

    private val analyzer = ClientInfoAnalyzer.instance

    @ParameterizedTest
    @MethodSource("deeplyNestedUserAgents")
    fun `analysing a deeply nested user agent on a small stack doesn't throw`(userAgent: TestArgument<String>) {

        val outcome = onASmallStack { catchingFailures { analyzer(userAgent.value) } }

        assertThat(outcome.isSuccess).isTrue()
    }

    private fun deeplyNestedUserAgents() = parameterizedTestArguments(
        "opening parentheses, as long as the analyzer parses" to "(".repeat(MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "nested comments, as long as the analyzer parses" to "Mozilla/5.0 " + "(a ".repeat((MAXIMUM_PARSED_USER_AGENT_LENGTH - 12) / 3),
        "opening parentheses, as long as a request's headers allow" to "(".repeat(REQUEST_HEADER_SIZE_LIMIT),
        "nested comments, as long as a request's headers allow" to "Mozilla/5.0 " + "(a ".repeat((REQUEST_HEADER_SIZE_LIMIT - 12) / 3),
    )

    private companion object {
        // Jetty's default limit on the size of a request's headers, which bounds any one header's value.
        const val REQUEST_HEADER_SIZE_LIMIT = 8 * 1024
    }
}
