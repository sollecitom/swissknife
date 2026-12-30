package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isNotNull
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.execution.utils.onAVirtualThread
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

// A User-Agent comes from the client, so its nesting is the client's to choose: reading the deepest one a request can carry stays within a request thread's stack.
@TestInstance(PER_CLASS)
class NestedUserAgentTests {

    private val analyzer = ClientInfoAnalyzer.instance

    @ParameterizedTest
    @MethodSource("deeplyNestedUserAgents")
    fun `analysing a deeply nested user agent on a request thread`(userAgent: TestArgument<String>) {

        val clientInfo = onAVirtualThread { analyzer(userAgent.value) }

        assertThat(clientInfo).isNotNull()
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
