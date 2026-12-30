package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.web.client.info.domain.ClientInfo
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.execution.utils.onASmallStack
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

// A User-Agent comes from the client, so its nesting is the client's to choose: analysing any one a request can carry neither throws, nor overflows the smallest stack a service runs with, nor takes long.
@TestInstance(PER_CLASS)
class NestedUserAgentTests {

    private val analyzer = ClientInfoAnalyzer.instance

    // Building the analyzer loads its rules, which takes seconds, so it happens before any analysis is timed.
    @BeforeAll
    fun buildTheAnalyzer() {
        val _ = analyzer(BROWSER_PREFIX)
    }

    @ParameterizedTest
    @MethodSource("deeplyNestedUserAgents")
    fun `analysing a deeply nested user agent on a small stack doesn't throw and is quick`(userAgent: TestArgument<String>) {

        val (outcome, elapsed) = measureTimedValue { onASmallStack { catchingFailures { analyzer(userAgent.value) } } }

        assertThat(outcome.isSuccess).isTrue()
        assertThat(elapsed).isLessThan(ANALYSIS_TIME_LIMIT)
    }

    @ParameterizedTest
    @MethodSource("userAgentsNestedBeyondTheCap")
    fun `a user agent nested deeper than the cap isn't analysed, so its client is unknown`(userAgent: TestArgument<String>) {

        val clientInfo = onASmallStack { analyzer(userAgent.value) }

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
    }

    private fun deeplyNestedUserAgents() = parameterizedTestArguments(
        "product groups as deep as the cap, closed, as long as the analyzer parses" to closedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "product groups as deep as the cap, unclosed, as long as the analyzer parses" to unclosedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "product groups deeper than the cap, closed, as long as the analyzer parses" to closedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_LENGTH, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "product groups deeper than the cap, unclosed, as long as the analyzer parses" to unclosedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_LENGTH, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "opening parentheses, as long as the analyzer parses" to "(".repeat(MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "nested comments, as long as the analyzer parses" to BROWSER_PREFIX + "(a ".repeat((MAXIMUM_PARSED_USER_AGENT_LENGTH - BROWSER_PREFIX.length) / 3),
        "product groups deeper than the cap, unclosed, as long as a request's headers allow" to unclosedProductGroups(depth = REQUEST_HEADER_SIZE_LIMIT, length = REQUEST_HEADER_SIZE_LIMIT),
        "opening parentheses, as long as a request's headers allow" to "(".repeat(REQUEST_HEADER_SIZE_LIMIT),
        "nested comments, as long as a request's headers allow" to BROWSER_PREFIX + "(a ".repeat((REQUEST_HEADER_SIZE_LIMIT - BROWSER_PREFIX.length) / 3),
    )

    private fun userAgentsNestedBeyondTheCap() = parameterizedTestArguments(
        "product groups one deeper than the cap, closed" to closedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH + 1, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "product groups one deeper than the cap, unclosed" to unclosedProductGroups(depth = MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH + 1, length = MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "brackets of every kind, one deeper than the cap" to BROWSER_PREFIX + "(a/1 [b/2 {c/3 ".repeat(3),
    )

    @ParameterizedTest
    @MethodSource("userAgentsWithMorePunctuationThanTheCap")
    fun `a user agent with more punctuation than the cap isn't analysed, quickly, so its client is unknown`(userAgent: TestArgument<String>) {

        val (clientInfo, elapsed) = measureTimedValue { onASmallStack { analyzer(userAgent.value) } }

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
        assertThat(elapsed).isLessThan(ANALYSIS_TIME_LIMIT)
    }

    // The costliest shapes probed: slashes multiplied by other tokens, spaces or brackets.
    private fun userAgentsWithMorePunctuationThanTheCap() = parameterizedTestArguments(
        "repeated slashes" to "Mozilla" + "/a".repeat((MAXIMUM_PARSED_USER_AGENT_LENGTH - "Mozilla".length) / 2),
        "slashes, then spaces" to ("Mozilla" + "/a".repeat(32) + " 1".repeat(MAXIMUM_PARSED_USER_AGENT_LENGTH)).take(MAXIMUM_PARSED_USER_AGENT_LENGTH),
        "product groups nested as deep as the cap, then brackets closed and opened" to (BROWSER_PREFIX + PRODUCT_GROUP.repeat(MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH) + ")(a".repeat(MAXIMUM_PARSED_USER_AGENT_LENGTH)).take(MAXIMUM_PARSED_USER_AGENT_LENGTH),
    )

    @ParameterizedTest
    @MethodSource("realUserAgents")
    fun `real user agents are analysed`(userAgent: TestArgument<String>) {

        val clientInfo = analyzer(userAgent.value)

        assertThat(clientInfo).isNotEqualTo(ClientInfo.unknown)
    }

    private fun realUserAgents() = parameterizedTestArguments(
        "Chrome on Windows" to REAL_BROWSER_USER_AGENT,
        "Chrome on Android" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36",
        "Safari on iOS" to "Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1",
        "an app's embedded browser, with nearly as much punctuation as the cap allows" to "Mozilla/5.0 (Linux; Android 4.4.2; Build/KVT49L) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/30.0.0.0 Safari/537.36 Instagram 41.0.0.13.92 Android (19/4.4.2; 200dpi; 800x1280; samsung; SM-T310; lt01wifi; smdk4x12; nl_NL; 103516643)",
    )

    @ParameterizedTest
    @MethodSource("userAgentsLongerThanTheCap")
    fun `a user agent longer than the cap isn't analysed, so its client is unknown`(userAgent: TestArgument<String>) {

        val clientInfo = analyzer(userAgent.value)

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
    }

    // A real browser's User-Agent, padded with flat products: one character over the cap, and over Yauaa's own default maximum, which used to report the client as a hacker's.
    private fun userAgentsLongerThanTheCap() = parameterizedTestArguments(
        "one character longer than the cap" to paddedTo(MAXIMUM_PARSED_USER_AGENT_LENGTH + 1),
        "longer than Yauaa's own default maximum" to paddedTo(YAUAA_DEFAULT_MAXIMUM_LENGTH + 1),
    )

    private fun paddedTo(length: Int): String = (REAL_BROWSER_USER_AGENT + " a".repeat(length)).take(length)

    // A browser's prefix, then product groups (`(a/1`) nested [depth] deep and closed, repeated as often as the punctuation cap allows, padded with letters up to [length] characters.
    private fun closedProductGroups(depth: Int, length: Int): String {
        val groupDepth = minOf(depth, (length - BROWSER_PREFIX.length) / (PRODUCT_GROUP.length + 1))
        val group = PRODUCT_GROUP.repeat(groupDepth) + ")".repeat(groupDepth)
        val groups = minOf((length - BROWSER_PREFIX.length) / group.length, maxOf(1, PUNCTUATION_AFTER_THE_PREFIX / (3 * groupDepth)))
        return paddedWithLetters(BROWSER_PREFIX + group.repeat(groups), length)
    }

    // A browser's prefix, then product groups (`(a/1`) nested [depth] deep and left open, then flat products as the punctuation cap allows, padded with letters up to [length] characters.
    private fun unclosedProductGroups(depth: Int, length: Int): String {
        val groupDepth = minOf(depth, (length - BROWSER_PREFIX.length) / PRODUCT_GROUP.length)
        val opened = BROWSER_PREFIX + PRODUCT_GROUP.repeat(groupDepth)
        val flatProducts = minOf((length - opened.length) / FLAT_PRODUCT.length, maxOf(0, (PUNCTUATION_AFTER_THE_PREFIX - 2 * groupDepth) / 2))
        return paddedWithLetters(opened + FLAT_PRODUCT.repeat(flatProducts), length)
    }

    private fun paddedWithLetters(text: String, length: Int): String = (text + "x".repeat(length)).take(length)

    private companion object {
        const val BROWSER_PREFIX = "Mozilla/5.0 "
        const val REAL_BROWSER_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        // Yauaa 8.4.0's default maximum User-Agent length (UserAgentStringMatchMaker.DEFAULT_USER_AGENT_MAX_LENGTH).
        const val YAUAA_DEFAULT_MAXIMUM_LENGTH = 2_048
        const val PRODUCT_GROUP = "(a/1"
        const val FLAT_PRODUCT = " a/1"
        // The punctuation a value may hold after the browser prefix's own (its slash and space), so the values at the caps are analysed rather than skipped.
        const val PUNCTUATION_AFTER_THE_PREFIX = MAXIMUM_PARSED_USER_AGENT_PUNCTUATION - 2
        // Jetty's default limit on the size of a request's headers, which bounds any one header's value.
        const val REQUEST_HEADER_SIZE_LIMIT = 8 * 1024
        // Far above the tens of milliseconds a value at the caps takes, and far below the seconds of CPU a deeply nested one took before the nesting cap.
        val ANALYSIS_TIME_LIMIT = 2.seconds
    }
}
