package sollecitom.libs.swissknife.logger.core.loggable

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class LoggableTypeTests {

    @Test
    fun `logging from code shared by a type and its subtypes`() {

        val component: Component = SpecialisedComponent()

        val logger = component.logger

        assertThat(logger.name).isEqualTo(SpecialisedComponent::class.java.name)
    }

    @Test
    fun `logging from an anonymous object`() {

        val component = object : LoggableType {}

        val logger = component.logger

        assertThat(logger.name).isEqualTo(LoggableTypeTests::class.java.name)
    }

    private open class Component : LoggableType

    private class SpecialisedComponent : Component()
}
