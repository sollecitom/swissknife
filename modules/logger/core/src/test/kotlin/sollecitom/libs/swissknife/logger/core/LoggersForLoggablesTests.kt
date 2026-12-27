package sollecitom.libs.swissknife.logger.core

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isSameInstanceAs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.defaults.DefaultLoggerFactory
import sollecitom.libs.swissknife.logger.core.loggable.Loggable

@TestInstance(PER_CLASS)
class LoggersForLoggablesTests {

    @Test
    fun `asking for the logger of an instance whose class logs with its companion object`() {

        val component = SelfLoggingComponent()

        val logger = JvmLoggerFactory.forLoggable(component)

        assertThat(logger).isSameInstanceAs(SelfLoggingComponent.logger)
    }

    @Test
    fun `asking for the logger of an instance of a subtype`() {

        val component: Component = SpecialisedComponent()

        val logger = JvmLoggerFactory.forLoggable(component)

        assertThat(logger.name).isEqualTo(SpecialisedComponent::class.java.name)
    }

    @Test
    fun `asking for the logger of an anonymous object`() {

        val component = object {}

        val logger = JvmLoggerFactory.forLoggable(component)

        assertThat(logger.name).isEqualTo(LoggersForLoggablesTests::class.java.name)
    }

    @Test
    fun `asking for the logger of a class that logs with its companion object`() {

        val logger = JvmLoggerFactory.forClass(SelfLoggingComponent::class)

        assertThat(logger).isSameInstanceAs(SelfLoggingComponent.logger)
    }

    @Test
    fun `asking for the logger of a companion object's class`() {

        val logger = JvmLoggerFactory.forClass(SelfLoggingComponent.Companion::class)

        assertThat(logger.name).isEqualTo(SelfLoggingComponent::class.java.name)
    }

    @Test
    fun `configuring the logging function after asking for a logger`() {

        val factory = DefaultLoggerFactory()
        val logger = factory.forLoggable(SelfLoggingComponent())
        val logged = mutableListOf<String>()

        factory.configure { loggingFunction = Log { entry -> logged += entry.message } }
        logger.info { "Configured later" }

        assertThat(logged).containsExactly("Configured later")
    }

    private class SelfLoggingComponent {

        companion object : Loggable()
    }

    private open class Component

    private class SpecialisedComponent : Component()
}
