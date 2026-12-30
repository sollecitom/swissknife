package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.web.client.info.domain.ClientInfo
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.time.Duration.Companion.milliseconds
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
    fun `ordinary concurrency gets every client analysed`() {

        val analyzer = YauaaClientInfoAnalyzer.withAPermitPerProcessor()
        REAL_USER_AGENTS.forEach { val _ = analyzer(it) }
        val start = CountDownLatch(1)

        val clients = Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val results = (1..CONCURRENT_REQUESTS).map { index -> CompletableFuture.supplyAsync({ start.await(); analyzer(REAL_USER_AGENTS[index % REAL_USER_AGENTS.size]) }, executor) }
            start.countDown()
            results.map { it.get(30, SECONDS) }
        }

        assertThat(clients.count { it == ClientInfo.unknown }).isEqualTo(0)
        assertThat(analyzer.skippedAnalyses).isEqualTo(0L)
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
        const val CONCURRENT_REQUESTS = 50
        val REAL_USER_AGENTS = listOf(
            CHROME_USER_AGENT,
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Safari/605.1.15",
            "Mozilla/5.0 (X11; Linux x86_64; rv:121.0) Gecko/20100101 Firefox/121.0",
        )
    }
}
