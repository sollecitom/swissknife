package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class DecodeRetryTests {

    @Test
    fun `waits the initial delay first, then doubles up to the maximum, and never runs out`() {

        val retry = DecodeRetry(initialDelay = 1.seconds, maximumDelay = 5.seconds)

        assertThat((1..5).map(retry::delayAfter)).isEqualTo(listOf(1.seconds, 2.seconds, 4.seconds, 5.seconds, 5.seconds))
        assertThat(retry.delayAfter(Int.MAX_VALUE)).isEqualTo(5.seconds)
    }

    @Test
    fun `the defaults wait a second, up to a minute`() {

        assertThat(DecodeRetry()).isEqualTo(DecodeRetry(initialDelay = 1.seconds, maximumDelay = 1.minutes))
    }

    @Test
    fun `equal when both delays are`() {

        assertThat(DecodeRetry(1.seconds, 2.seconds).hashCode()).isEqualTo(DecodeRetry(1.seconds, 2.seconds).hashCode())
        assertThat(DecodeRetry(1.seconds, 2.seconds)).isNotEqualTo(DecodeRetry(1.seconds, 3.seconds))
        assertThat(PulsarStreamConsumerOptions()).isEqualTo(PulsarStreamConsumerOptions(DecodeRetry()))
    }

    @Test
    fun `a delay that isn't positive, or a maximum below the initial delay, is refused`() {

        assertThat(catchingFailures { DecodeRetry(initialDelay = Duration.ZERO) }).failedThrowing<IllegalArgumentException>()
        assertThat(catchingFailures { DecodeRetry(initialDelay = 2.seconds, maximumDelay = 1.seconds) }).failedThrowing<IllegalArgumentException>()
    }
}
