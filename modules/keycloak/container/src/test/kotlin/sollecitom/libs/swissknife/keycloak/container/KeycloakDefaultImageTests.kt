package sollecitom.libs.swissknife.keycloak.container

import assertk.assertThat
import assertk.assertions.contains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class KeycloakDefaultImageTests {

    @Test
    fun `creating a container of the default version`() {

        val image = Keycloak.newContainer().dockerImageName

        assertThat(image).contains("@sha256:")
    }
}
