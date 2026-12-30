package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.pulsar.domain.PulsarClientConfiguration
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarStreamConsumerOptionsTests {

    private val configuration = PulsarClientConfiguration(root = "pulsar")

    @Test
    fun `options from a client's settings carry its consumer hand-over limit`() {

        val settings = configuration.settings(Environment.from(configuration.brokerUrl.name to "pulsar://localhost:6650", configuration.consumerHandOverLimit.name to "3m"))

        val options = settings.consumerOptions(decodeRetry = DecodeRetry(initialDelay = 2.seconds))

        assertThat(options).isEqualTo(PulsarStreamConsumerOptions(decodeRetry = DecodeRetry(initialDelay = 2.seconds), consumerHandOverLimit = 3.minutes))
    }

    @Test
    fun `the hand-over limit defaults to the client setting's default`() {

        assertThat(PulsarStreamConsumerOptions().consumerHandOverLimit).isEqualTo(PulsarClientConfiguration.defaultConsumerHandOverLimit)
    }

    @Test
    fun `each segment prefetches 1,000 messages by default, as the v4 adapter's consumers did, and a caller can choose fewer`() {

        assertThat(PulsarStreamConsumerOptions().receiveQueueSize).isEqualTo(1_000)
        assertThat(PulsarStreamConsumerOptions(receiveQueueSize = 25).receiveQueueSize).isEqualTo(25)
    }

    @Test
    fun `a receive queue below one message is refused`() {

        assertThat(catchingFailures { PulsarStreamConsumerOptions(receiveQueueSize = 0) }).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `a hand-over limit that isn't positive is refused`() {

        assertThat(catchingFailures { PulsarStreamConsumerOptions(consumerHandOverLimit = Duration.ZERO) }).failedThrowing<IllegalArgumentException>()
    }
}
