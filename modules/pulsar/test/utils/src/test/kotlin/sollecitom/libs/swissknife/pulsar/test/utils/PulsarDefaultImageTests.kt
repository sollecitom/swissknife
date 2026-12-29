package sollecitom.libs.swissknife.pulsar.test.utils

import assertk.assertThat
import assertk.assertions.contains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class PulsarDefaultImageTests {

    @Test
    fun `creating a container of the default version`() {

        val image = newPulsarContainer().dockerImageName

        assertThat(image).contains("@sha256:")
    }
}
