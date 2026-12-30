package sollecitom.libs.swissknife.web.client.info.analyzer

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.web.client.info.domain.*
import nl.basjes.parse.useragent.AgentField
import nl.basjes.parse.useragent.UserAgent
import nl.basjes.parse.useragent.UserAgentAnalyzer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit.NANOSECONDS
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

val ClientInfoAnalyzer.Companion.instance: ClientInfoAnalyzer get() = YauaaClientInfoAnalyzer.ofTheProcess

/**
 * The longest User-Agent the analyzer parses; a longer one isn't parsed, so its client is unknown.
 * Parsing costs time that grows with the square of the value's length (about 0.8 seconds at 512 characters), on every request, so the cap is low: browsers' User-Agents are 100 to 200 characters, though some apps' embedded browsers write longer ones, whose clients are then unknown.
 * The length is checked before Yauaa runs; Yauaa's own maximum, set to this too, would report an over-long value's client as a hacker's, which mislabels a legitimate long User-Agent.
 * Its nesting is bounded on its own, by [MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH].
 */
const val MAXIMUM_PARSED_USER_AGENT_LENGTH = 256

/**
 * The deepest bracket nesting (`(`, `[` or `{` not yet closed, of any kind) a User-Agent the analyzer parses may reach; a deeper one isn't parsed, so its client is unknown.
 * Yauaa's parser recurses with the value's nesting, and a stack overflow while serving a request halts the process: 512 characters of unclosed `(a/1` overflow a 512 KiB stack, and cost seconds of CPU on a larger one.
 * The nesting is measured without recursion before Yauaa runs, and the cap is pinned by a test on the smallest stack a service runs with. Real User-Agents nest a few levels at most.
 */
const val MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH = 8

/**
 * The most punctuation characters (anything but a letter, a digit, `.`, `_` or `-`; spaces, `/`, `;`, `,` and brackets included) a User-Agent the analyzer parses may have; one with more isn't parsed, so its client is unknown.
 * Yauaa's parsing time grows with the number of `/` multiplied by the other tokens: 256 characters of `/a` took about a third of a second, and `(a/1` groups followed by `)(a` as long. Across Yauaa's own 3,766 real test User-Agents of at most 256 characters,
 * the median has 22 such characters and 99.58% have at most 48; parsing one takes 0.2 ms at the median and 6 ms at most, and the costliest shapes within this cap took about 55 to 70 ms, against 300 ms without it.
 */
const val MAXIMUM_PARSED_USER_AGENT_PUNCTUATION = 48

/**
 * Analyses User-Agents with Yauaa, at most [concurrentAnalyses]' permits at once: a request that finds none free within [permitWait] gets an unknown client, so however costly the values clients send, at most that many analyses run at once.
 * The process's one, [ofTheProcess], has a permit per two available processors (at least one) and waits [PERMIT_WAIT]: a flood of crafted values, each costing about 60 ms within the caps, keeps at most half the cores busy, leaving the rest to serve requests,
 * while real parses take 0.2 ms, so ordinary traffic finds a permit within the wait. With a permit per processor, such a flood could keep every core busy at about 15 crafted values a second per core.
 * A request interrupted while waiting gets an unknown client too, with its interrupt flag kept set, as client information is never worth failing a request for.
 * Each skipped analysis is counted, and the count logged at most once every [REJECTIONS_REPORT_INTERVAL] while it rises, so an operator sees when clients go unanalysed.
 */
internal class YauaaClientInfoAnalyzer(private val concurrentAnalyses: Semaphore, private val permitWait: Duration = PERMIT_WAIT) : ClientInfoAnalyzer {

    private val skipped = AtomicLong()
    private val lastReport = AtomicReference<TimeMark?>(null)

    /** How many analyses found no permit within [permitWait], or were interrupted waiting for one, so far. */
    val skippedAnalyses: Long get() = skipped.get()

    override fun invoke(userAgentValue: String): ClientInfo {

        if (userAgentValue.length > MAXIMUM_PARSED_USER_AGENT_LENGTH || userAgentValue.bracketNestingDepth() > MAXIMUM_PARSED_USER_AGENT_NESTING_DEPTH || userAgentValue.count { it.isPunctuation() } > MAXIMUM_PARSED_USER_AGENT_PUNCTUATION) {
            return ClientInfo.unknown
        }
        if (!aPermitWithinTheWait()) {
            recordASkippedAnalysis()
            return ClientInfo.unknown
        }
        val userAgent = try {
            analyzer.parse(userAgentValue)
        } finally {
            concurrentAnalyses.release()
        }
        if (userAgent.hasSyntaxError()) {
            logger.warn { "User agent has syntax error! Value is ${userAgentValue.asLoggedText()}" } // TODO throw here instead?
        }
        return userAgent.adapted().data()
    }

    // An interrupted wait counts as finding no permit, and keeps the thread's interrupt flag set for the code that reads it.
    private fun aPermitWithinTheWait(): Boolean = try {
        concurrentAnalyses.tryAcquire(permitWait.inWholeNanoseconds, NANOSECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    // Logs the count when the last report is older than the interval, or there's none; when calls race, the one that moves the report on logs.
    private fun recordASkippedAnalysis() {

        val count = skipped.incrementAndGet()
        val last = lastReport.get()
        if (last != null && last.elapsedNow() < REJECTIONS_REPORT_INTERVAL) return
        if (lastReport.compareAndSet(last, TimeSource.Monotonic.markNow())) {
            logger.warn { "$count User-Agent analyses so far found no analysis permit free within $permitWait, so their clients are unknown" }
        }
    }

    companion object : Loggable() {

        /** How long an analysis waits for a permit before its client is unknown. */
        val PERMIT_WAIT = 5.milliseconds

        /** The least time between two logs of the count of skipped analyses. */
        val REJECTIONS_REPORT_INTERVAL = 1.minutes

        /** The process's analyzer: a permit per two available processors, at least one. */
        val ofTheProcess: ClientInfoAnalyzer by lazy { withAPermitPerTwoProcessors() }

        /** An analyzer with a permit per two available processors, at least one, as the process's has. */
        fun withAPermitPerTwoProcessors(): YauaaClientInfoAnalyzer = YauaaClientInfoAnalyzer(Semaphore(maxOf(1, Runtime.getRuntime().availableProcessors() / 2)))

        // Built once, on first use, for every instance: building it loads Yauaa's rules, which takes seconds and much memory.
        private val analyzer by lazy { UserAgentAnalyzer.newBuilder().hideMatcherLoadStats().withAllFields().withUserAgentMaxLength(MAXIMUM_PARSED_USER_AGENT_LENGTH).build() }

        private fun Char.isPunctuation(): Boolean = !isLetterOrDigit() && this != '.' && this != '_' && this != '-'
    }

    // The most brackets of any kind open at once, read in one pass; a closing bracket with none open is ignored.
    private fun String.bracketNestingDepth(): Int {

        var depth = 0
        var deepest = 0
        for (character in this) {
            when (character) {
                '(', '[', '{' -> {
                    depth++
                    deepest = maxOf(deepest, depth)
                }
                ')', ']', '}' -> depth = maxOf(depth - 1, 0)
            }
        }
        return deepest
    }

    private fun UserAgent.ImmutableUserAgent.adapted(): YauaaClientInfoAdapter = YauaaClientInfoAdapter(this)

    private fun YauaaClientInfoAdapter.data(): ClientInfo = ClientInfo(device, operatingSystem, layoutEngine, agent)

    private data class YauaaClientInfoAdapter(private val userAgent: UserAgent.ImmutableUserAgent) {

        val device by lazy { Device(className = deviceClass.valueAsNameOrNull(), name = deviceName.valueAsNameOrNull(), brand = deviceBrand.valueAsNameOrNull()) }
        val operatingSystem by lazy { OperatingSystem(className = operatingSystemClass.valueAsNameOrNull(), name = operatingSystemName.valueAsNameOrNull(), version = operatingSystemVersion.valueAsNameOrNull()) }
        val layoutEngine by lazy { LayoutEngine(className = layoutEngineClass.valueAsNameOrNull(), name = layoutEngineName.valueAsNameOrNull(), version = layoutEngineVersion.valueAsNameOrNull()) }
        val agent by lazy { Agent(className = agentClass.valueAsNameOrNull(), name = agentName.valueAsNameOrNull(), version = agentVersion.valueAsNameOrNull()) }

        private val AgentField.isUnknown: Boolean get() = confidence <= 0 || isDefaultValue

        private fun AgentField.valueAsNameOrNull(): Name? = takeUnless { it.isUnknown }?.let { value }?.let(::Name)

        private val deviceClass get() = field(UserAgent.DEVICE_CLASS)
        private val deviceName get() = field(UserAgent.DEVICE_NAME)
        private val deviceBrand get() = field(UserAgent.DEVICE_BRAND)

        private val operatingSystemClass get() = field(UserAgent.OPERATING_SYSTEM_CLASS)
        private val operatingSystemName get() = field(UserAgent.OPERATING_SYSTEM_NAME)
        private val operatingSystemVersion get() = field(UserAgent.OPERATING_SYSTEM_VERSION)
        private val operatingSystemVersionMajor get() = field(UserAgent.OPERATING_SYSTEM_VERSION_MAJOR)
        private val operatingSystemNameVersion get() = field(UserAgent.OPERATING_SYSTEM_NAME_VERSION)
        private val operatingSystemNameVersionMajor get() = field(UserAgent.OPERATING_SYSTEM_NAME_VERSION_MAJOR)

        private val layoutEngineClass get() = field(UserAgent.LAYOUT_ENGINE_CLASS)
        private val layoutEngineName get() = field(UserAgent.LAYOUT_ENGINE_NAME)
        private val layoutEngineVersion get() = field(UserAgent.LAYOUT_ENGINE_VERSION)
        private val layoutEngineVersionMajor get() = field(UserAgent.LAYOUT_ENGINE_VERSION_MAJOR)
        private val layoutEngineNameVersion get() = field(UserAgent.LAYOUT_ENGINE_NAME_VERSION)
        private val layoutEngineNameVersionMajor get() = field(UserAgent.LAYOUT_ENGINE_NAME_VERSION_MAJOR)

        private val agentClass get() = field(UserAgent.AGENT_CLASS)
        private val agentName get() = field(UserAgent.AGENT_NAME)
        private val agentVersion get() = field(UserAgent.AGENT_VERSION)
        private val agentVersionMajor get() = field(UserAgent.AGENT_VERSION_MAJOR)
        private val agentNameVersion get() = field(UserAgent.AGENT_NAME_VERSION)
        private val agentNameVersionMajor get() = field(UserAgent.AGENT_NAME_VERSION_MAJOR)

        private fun field(name: String): AgentField = userAgent.get(name)

        data class Field(val name: String, val value: String, val confidence: Long, val isDefaultValue: Boolean) {

            val isUnknown get() = confidence <= 0 || isDefaultValue
        }
    }
}

// The client's text as a log line shows it: quoted, with control and non-ASCII characters escaped, so it can't forge or split lines. Within the length cap, so it's short.
// A local copy until core-domain's OutsideText (moving there on the Pulsar branch) can replace it.
internal fun String.asLoggedText(): String = buildString {
    append('\'')
    for (character in this@asLoggedText) {
        when {
            character == '\'' || character == '\\' -> append('\\').append(character)
            character.code in 0x20..0x7E -> append(character)
            else -> append("\\u").append(character.code.toString(16).padStart(4, '0'))
        }
    }
    append('\'')
}
