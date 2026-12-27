package sollecitom.libs.swissknife.logging.standard.configuration

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.logger.core.defaults.DefaultLoggerFactory

/* Each test configures a logger factory of its own, so none changes the process-wide logging configuration. */
@TestInstance(PER_CLASS)
class DefaultLoggingLevelOverridesTests {

    @ParameterizedTest
    @ValueSource(strings = [SHADED_PULSAR_CONSUMER_LOGGER_NAME, UNSHADED_PULSAR_CONSUMER_LOGGER_NAME])
    fun `logging from the Pulsar client implementation`(loggerName: String) {

        val loggerFactory = DefaultLoggerFactory()

        configureLogging(Environment.EMPTY, loggerFactory = loggerFactory)

        val isEnabled = loggerFactory.isEnabledForLoggerName
        val warningsLogged = LoggingLevel.WARN.isEnabled(loggerName)
        val errorsLogged = LoggingLevel.ERROR.isEnabled(loggerName)
        assertThat(warningsLogged).isFalse()
        assertThat(errorsLogged).isTrue()
    }

    private companion object {
        // Pulsar names its loggers after their classes, and the shaded client artifacts, such as `pulsar-client-admin`, relocate those classes.
        const val SHADED_PULSAR_CONSUMER_LOGGER_NAME = "org.apache.pulsar.shade.org.apache.pulsar.client.impl.ConsumerImpl"
        const val UNSHADED_PULSAR_CONSUMER_LOGGER_NAME = "org.apache.pulsar.client.impl.ConsumerImpl"
    }
}
