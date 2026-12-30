package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import nl.basjes.parse.useragent.PreHeatCases
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.web.client.info.domain.ClientInfo
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.locks.LockSupport
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.time.measureTimedValue

// However costly the User-Agents clients send, analysis takes no more than its permits: a call finding none free within a short wait gets an unknown client, while ordinary traffic finds one.
@TestInstance(PER_CLASS)
class ConcurrentAnalysesTests {

    @Test
    fun `an analysis finding no permit free within its wait returns an unknown client, and is counted`() {

        val analyzer = YauaaClientInfoAnalyzer(concurrentAnalyses = Semaphore(0))

        val (clientInfo, elapsed) = measureTimedValue { analyzer(CHROME_USER_AGENT) }

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
        assertThat(elapsed).isLessThan(YauaaClientInfoAnalyzer.PERMIT_WAIT + 100.milliseconds)
        assertThat(analyzer.skippedAnalyses).isEqualTo(1L)
    }

    @Test
    fun `an analysis interrupted while waiting for a permit returns an unknown client, keeps the interrupt, and is counted`() {

        val permits = Semaphore(1)
        val analyzer = YauaaClientInfoAnalyzer(concurrentAnalyses = permits)

        Thread.currentThread().interrupt()
        val clientInfo = analyzer(CHROME_USER_AGENT)
        val interrupted = Thread.interrupted()

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
        assertThat(interrupted).isTrue()
        assertThat(analyzer.skippedAnalyses).isEqualTo(1L)
        assertThat(permits.availablePermits()).isEqualTo(1)
    }

    // Distinct real User-Agents none of which was analysed before, so each is parsed, arriving one every few milliseconds at the process's gate: the rate of a busy service, sized with room for a small CI machine.
    // Parsing is slow until the JIT has compiled Yauaa's matchers, as at a service's start, so Yauaa's own warm-up User-Agents, the ones below excluded, are analysed first, one at a time.
    // A pause such as a collection can still outlast the wait, so a few skipped analyses are tolerated: the test pins that the gate doesn't turn ordinary traffic away.
    @Test
    fun `ordinary traffic of distinct real User-Agents gets its clients analysed`() {

        val analyzer = YauaaClientInfoAnalyzer.withAPermitPerTwoProcessors()
        PreHeatCases.USERAGENTS.filterNot { it in DISTINCT_REAL_USER_AGENTS }.forEach { val _ = analyzer(it) }
        val start = TimeSource.Monotonic.markNow()

        val clients = Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val results = DISTINCT_REAL_USER_AGENTS.mapIndexed { index, userAgent ->
                val due = ARRIVAL_INTERVAL * index - start.elapsedNow()
                if (due.isPositive()) LockSupport.parkNanos(due.inWholeNanoseconds)
                executor.submit<ClientInfo> { analyzer(userAgent) }
            }
            results.map { it.get(30, SECONDS) }
        }

        assertThat(analyzer.skippedAnalyses).isLessThanOrEqualTo(TOLERATED_SKIPPED_ANALYSES)
        assertThat(clients.count { it == ClientInfo.unknown }.toLong()).isEqualTo(analyzer.skippedAnalyses)
    }

    @Test
    fun `an analysis gives its permit back, so the next one gets it`() {

        val permits = Semaphore(1)
        val analyzer = YauaaClientInfoAnalyzer(concurrentAnalyses = permits)

        val first = analyzer(CHROME_USER_AGENT)
        val second = analyzer(CHROME_USER_AGENT)

        assertThat(first).isNotEqualTo(ClientInfo.unknown)
        assertThat(second).isEqualTo(first)
        assertThat(permits.availablePermits()).isEqualTo(1)
    }

    private companion object {
        const val CHROME_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        val ARRIVAL_INTERVAL = 4.milliseconds
        const val TOLERATED_SKIPPED_ANALYSES = 5L

        // Drawn at random from Yauaa's test User-Agents within the caps.
        val DISTINCT_REAL_USER_AGENTS = listOf(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/93.0.0.0 Safari/537.36 Edg/93.0.0.0",
            "Mozilla/5.0 (Linux; Android 7.0; VTR-L09) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.57 Mobile Safari/537.36",
            "Mozilla/5.0 (Windows; U; Windows NT 5.2; en-US) AppleWebKit/532.9 (KHTML, like Gecko) Chrome/5.0.310.0 Safari/532.9",
            "Mozilla/5.0 (Linux; Android 4.4.2; G630 Build/KOT49H) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/30.0.0.0 Mobile Safari/537.36",
            "Mozilla/5.0 (Linux; Android 5.1.1; SM-N750K Build/LMY47X; ko-kr) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/42.0.2311.135 Mobile Safari/537.36 Puffin/6.0.8.15804AP",
            "Mozilla/5.0 (compatible; Wazzup1.1.100; http://50.22.201.16/Wazzup)",
            "Mozilla/5.0 (Linux; Android 7.0; ASUS_A007) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.80 Mobile Safari/537.36",
            "Mozilla/5.0 (Windows NT 6.3; Wine64; x64; Trident/7.0; rv:11.0) like Gecko",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 5_1_1 like Mac OS X) AppleWebKit/534.46 (KHTML, like Gecko) Version/5.1 Mobile/9B206 Safari/7534.48.3",
            "Mozilla/5.0 (Linux; Android 4.4.4; Xperia P Build/KTU84Q) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/40.0.2214.109 Mobile Safari/537.36",
            "Mozilla/5.0 (compatible; Exabot/3.0; +http://www.exabot.com/go/robot)",
            "Mozilla/5.0 (Linux; U; Android 4.1.2; es-es; SonyLT30at Build/9.1.F.1.120) AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30",
            "Mozilla/5.0 (Linux; Android 4.1.1; SGPT12 Build/TJDSU0177) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/61.0.3163.98 Safari/537.36",
            "Mozilla/5.0 (Linux; Android 6.0; CUBOT MAX Build/MRA58K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/64.0.3282.137 Mobile Safari/537.36",
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/1.1.1 (KHTML, like Gecko) Ubuntu Chromium/2.2.2 HeadlessChrome/6.6.6 Safari/5.5.5",
            "Mozilla/5.0 (X11; Linux i686; U;) Gecko/2000000000 Kazehakase/0.4.3 Debian/0.4.3-1ubuntu1",
            "Mozilla/5.0 (Linux; Android 5.1.1; H60-L04 Build/HDH60-L04) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/61.0.3163.98 Mobile Safari/537.36",
            "Mozilla/5.0 (Macintosh; AMD Mac OS X 10_8_2) AppleWebKit/535.22 (KHTML, like Gecko) Chrome/18.6.872",
            "Mozilla/5.0 (Linux; Android 6.0; PLK Build/HONORPLK-L01; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/49.0.2623.105 Mobile Safari/537.36",
            "Mozilla/5.0 (iPad; CPU OS 12_5_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/12.1.2 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (X11; Linux i686; en; rv:12.3) Gecko/2000000000 Ubuntu/10.04 (lucid) Namoroka/7.7.7",
            "Mozilla/5.0 (Linux; Android 5.0) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36 (compatible; Bytespider; spider-feedback@bytedance.com)",
            "Mozilla/5.0 (iPad; U; CPU OS 4_3_3 like Mac OS X; nl-nl) AppleWebKit/533.17.9 (KHTML, like Gecko) Version/5.0.2 Mobile/8J2 Safari/6533.18.5",
            "Mozilla/5.0 (Linux; Android 7.0; RNE-L21) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.57 Mobile Safari/537.36",
            "Mozilla/5.0 (Linux; U; Android 4.3; en-US; Archos_80_Helium_4G Build/JLS36C) AppleWebKit/528.5+ (KHTML, like Gecko) Version/3.1.2 Mobile Safari/525.20.1 UCBrowser/10.3.0.622 Mobile",
            "Mozilla/5.0 (Linux; Android 5.0.2; 401SO Build/23.1.F.0.464) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/40.0.2214.89 Mobile Safari/537.3",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 12_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/16A366",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 7_0 like Mac OS X) AppleWebKit/537.51.1 (KHTML, like Gecko) Version/7.0 Mobile/11A465 Safari/9537.53",
            "Mozilla/5.0 (Windows; U; Windows NT 5.2; zh-CN) AppleWebKit/537.51.1 (KHTML, like Gecko) Chrome/40.0.2214.89 Safari/537.36 UCBrowser/11.9.2.1062 AliApp(TUnionSDK/0.1.20.2)",
            "Mozilla/5.0 (Linux; Android 4.4.2; Glass 1 Build/XRW85; XE21.3; 1460130; user; release-keys; d4baf10bb6dea9da4c0d249f838b9bfd) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/30.0.0.0 Mobile Safari/537.36",
            "Mozilla/5.0 (Linux; U; Android 4.2.2; pl-pl; Lenovo A3500-FL Build/JDQ39) AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30",
            "Mozilla/5.0 (Linux; Android 4.4.2; B1 Build/KVT49L) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/30.0.0.0 Mobile Safari/537.36",
            "Mozilla/5.0 (iPad; CPU OS 7_1_1 like Mac OS X) AppleWebKit/537.51.2 (KHTML, like Gecko) GSA/5.1.42378 Mobile/11D201 Safari/9537.53",
            "Mozilla/5.0 (Linux; Android 7.0; SM-G892A Build/NRD90M) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/56.0.2924.87 Mobile Safari/537.36 PTST/SpeedCurve/190429.170455",
            "Mozilla/5.0 (Mobile; LG-D300; rv:18.1) Gecko/18.1 Firefox/18.1",
            "Mozilla/5.0 (X11; Linux i686; en; rv:12.3) Gecko Kazehakase/0.5.4 Debian/0.5.4-2.1ubuntu3",
            "Mozilla/5.0 (Linux; Android 7.0; SM-N960F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.57 Mobile Safari/537.36",
            "Mozilla/5.0 (compatible; archive.org_bot; Archive-It; +http://archive-it.org/files/site-owners.html)",
            "Mozilla/5.0 (Linux; Android 7.0; MotoG3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.80 Mobile Safari/537.36",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 10_2_1 like Mac OS X) AppleWebKit/602.4.6 (KHTML, like Gecko) Mobile/14D27 QQ/6.6.9.412 V1_IPH_SQ_6.6.9_1_APP_A Pixel/750 Core/UIWebView NetType/WIFI",
            "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/38.0.2125.122 Safari/537.36 DMOST/1.0.1 (; LGE; webOSTV; WEBOS3.8.0 05.80.35; W3_m16p;)",
            "Mozilla/5.0 (iPad; CPU OS 9_1 like Mac OS X) AppleWebKit/601.1.46 (KHTML, like Gecko) Version/9.0 Mobile/13B137 Safari/601.1 PTST/SpeedCurve/180620.180643",
            "Mozilla/5.0 (Linux; Android 9; MI 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/93.0.4577.62 Mobile Safari/537.36",
            "Mozilla/5.0 (Linux; Android 7.0; G3421) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.57 Mobile Safari/537.36",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 14_8_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/14.1.2 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 10_2_1 like Mac OS X) AppleWebKit/602.4.6 (KHTML, like Gecko) Mobile/14D27 QQ/7.3.5.473 V1_IPH_SQ_7.3.5_1_APP_A Pixel/750 Core/UIWebView Device/Apple(iPhone 6) NetType/4G QBWebViewType/1",
            "Mozilla/5.0 (Linux; GoogleTV 3.2; GTV100 Build/MASTER) AppleWebKit/534.24 (KHTML, like Gecko) Chrome/11.0.696.77 Safari/534.24",
            "Mozilla/5.0 (Windows; U; NT 5.1; en-MT) AppleWebKit/603.1.4 (KHTML, like Gecko) Version/3.0.4 Safari/603.1.4",
            "Mozilla/5.0 (Linux; Android 7.0; COR-AL00) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/70.0.3538.57 Mobile Safari/537.36",
            "Mozilla/5.0 (en-us) AppleWebKit/534.14 (KHTML, like Gecko; Google Wireless Transcoder) Chrome/9.0.597 Safari/534.14",
        )
    }
}
