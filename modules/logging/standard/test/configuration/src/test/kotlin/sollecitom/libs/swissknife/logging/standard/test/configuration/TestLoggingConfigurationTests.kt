package sollecitom.libs.swissknife.logging.standard.test.configuration

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.LoggingLevel

/* This module's own tests run with it on their runtime classpath, so they only read the process-wide logging configuration it set up, and never change it. Left alone, the logger factory logs every level. */
@TestInstance(PER_CLASS)
class TestLoggingConfigurationTests {

    @Test
    fun `running tests with the test logging configuration on the runtime classpath`() {

        val isEnabled = JvmLoggerFactory.isEnabledForLoggerName

        val debugLogged = LoggingLevel.DEBUG.isEnabled(LOGGER_NAME)
        val infoLogged = LoggingLevel.INFO.isEnabled(LOGGER_NAME)

        assertThat(debugLogged).isFalse()
        assertThat(infoLogged).isTrue()
    }

    private companion object {
        const val LOGGER_NAME = "some.logger"
    }
}
