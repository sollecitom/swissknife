package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol.ids

import assertk.assertThat
import assertk.assertions.endsWith
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class OutsideTextTests {

    @Test
    fun `printable text is kept as it is`() {

        assertThat(OutsideText.forLogs("-:TOPIC:topic://t/n/orders")).isEqualTo("-:TOPIC:topic://t/n/orders")
    }

    @Test
    fun `backslashes and control or non-printing characters are escaped`() {

        assertThat(OutsideText.forLogs("a\\b\u0000c\nd\u202ee\u2028")).isEqualTo("a\\u005cb\\u0000c\\u000ad\\u202ee\\u2028")
    }

    @Test
    fun `long text is cut, stating its full length`() {

        val logged = OutsideText.forLogs("\u0001".repeat(1_000))

        assertThat(logged).endsWith("… (1000 characters)")
        assertThat(logged.substringBefore("…").length).isLessThanOrEqualTo(OutsideText.MAX_LENGTH)
    }
}
