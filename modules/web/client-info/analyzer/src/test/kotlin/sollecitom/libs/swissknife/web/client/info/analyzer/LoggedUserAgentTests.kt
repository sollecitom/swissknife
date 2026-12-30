package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments

// A User-Agent is the client's text, so the analyzer's warning shows it in a form that can't forge or split a log line.
@TestInstance(PER_CLASS)
class LoggedUserAgentTests {

    @ParameterizedTest
    @MethodSource("userAgents")
    fun `a user agent is logged quoted, with anything but printable ASCII escaped`(case: TestArgument<Pair<String, String>>) {

        val (userAgent, logged) = case.value

        assertThat(userAgent.asLoggedText()).isEqualTo(logged)
    }

    private fun userAgents() = parameterizedTestArguments(
        "printable ASCII" to ("Mozilla/5.0 (X11)" to "'Mozilla/5.0 (X11)'"),
        "a line break and a forged line" to ("a\n[ERROR] forged" to "'a\\u000a[ERROR] forged'"),
        "a carriage return and a tab" to ("a\r\tb" to "'a\\u000d\\u0009b'"),
        "quotes and backslashes" to ("it's \\ here" to "'it\\'s \\\\ here'"),
        "non-ASCII characters" to ("café \u202E" to "'caf\\u00e9 \\u202e'"),
    )
}
