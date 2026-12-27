package sollecitom.libs.swissknife.logger.extensions

import assertk.assertThat
import assertk.assertions.isSameInstanceAs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.loggable.Loggable

@TestInstance(PER_CLASS)
class ObjectLoggerTests {

    @Test
    fun `logging on behalf of an object whose class logs with its companion object`() {

        val component = SelfLoggingComponent()

        val logger = component.logger

        assertThat(logger).isSameInstanceAs(SelfLoggingComponent.logger)
    }

    private class SelfLoggingComponent {

        companion object : Loggable()
    }
}
