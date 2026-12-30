package sollecitom.libs.swissknife.web.client.info.analyzer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.web.client.info.domain.ClientInfo
import java.util.concurrent.Semaphore
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTimedValue

// However costly the User-Agents clients send, analysis takes no more than its permits: a call finding none free gets an unknown client at once.
@TestInstance(PER_CLASS)
class ConcurrentAnalysesTests {

    @Test
    fun `an analysis finding no permit free returns an unknown client at once`() {

        val analyzer = YauaaClientInfoAnalyzer(concurrentAnalyses = Semaphore(0))

        val (clientInfo, elapsed) = measureTimedValue { analyzer(CHROME_USER_AGENT) }

        assertThat(clientInfo).isEqualTo(ClientInfo.unknown)
        assertThat(elapsed).isLessThan(100.milliseconds)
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
    }
}
