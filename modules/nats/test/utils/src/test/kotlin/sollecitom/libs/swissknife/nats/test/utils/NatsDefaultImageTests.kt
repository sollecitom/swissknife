package sollecitom.libs.swissknife.nats.test.utils

import assertk.assertThat
import assertk.assertions.contains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class NatsDefaultImageTests {

    @Test
    fun `creating a container of the default version`() {

        val image = NatsContainer().dockerImageName

        assertThat(image).contains("@sha256:")
    }
}
