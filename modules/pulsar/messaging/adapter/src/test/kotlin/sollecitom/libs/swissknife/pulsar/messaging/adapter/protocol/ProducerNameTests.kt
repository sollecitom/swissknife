package sollecitom.libs.swissknife.pulsar.messaging.adapter.protocol

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name

@TestInstance(PER_CLASS)
class ProducerNameTests {

    @Test
    fun `a segment producer's suffix is dropped, giving the name the producer was given`() {

        assertThat(producerNameOf("orders.producer.node-1-seg-12")).isEqualTo(Name("orders.producer.node-1"))
    }

    @Test
    fun `a name without the suffix stays as it is`() {

        assertThat(producerNameOf("orders.producer.node-1")).isEqualTo(Name("orders.producer.node-1"))
    }

    @Test
    fun `a name that is nothing but the suffix stays as it was delivered`() {

        assertThat(producerNameOf("-seg-3")).isEqualTo(Name("-seg-3"))
    }
}
