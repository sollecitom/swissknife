package sollecitom.libs.swissknife.logging.standard.configuration

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class LoggingLevelConfigurationTests {

    @Test
    fun `configuring per-logger levels, spaced and in lower case, over the default ones`() {

        val environment = Environment.from(StandardLoggingConfiguration.minimumLoggingLevelOverrides.environmentName to " com.foo = debug , org.eclipse.jetty=error ")

        val customizer = StandardLoggingConfiguration(environment)

        assertThat(customizer.minimumLoggingLevelOverrides).isEqualTo(StandardLoggingConfiguration.defaultMinimumLoggingLevelOverrides + mapOf("org.eclipse.jetty" to LoggingLevel.ERROR, "com.foo" to LoggingLevel.DEBUG))
    }

    @Test
    fun `configuring the default level, spaced and in lower case`() {

        val environment = Environment.from(StandardLoggingConfiguration.minimumLoggingLevel.environmentName to " warn ")

        val customizer = StandardLoggingConfiguration(environment)

        assertThat(customizer.minimumLoggingLevel).isEqualTo(LoggingLevel.WARN)
    }

    @Test
    fun `configuring logging from an environment that sets nothing`() {

        val customizer = StandardLoggingConfiguration(Environment.EMPTY)

        assertThat(customizer.minimumLoggingLevel).isEqualTo(StandardLoggingConfiguration.defaultMinimumLoggingLevel)
        assertThat(customizer.minimumLoggingLevelOverrides).isEqualTo(StandardLoggingConfiguration.defaultMinimumLoggingLevelOverrides)
    }

    @Test
    fun `attempting to configure an empty default level, an override without a level and an unknown format`() {

        val environment = Environment.from(
            StandardLoggingConfiguration.minimumLoggingLevel.environmentName to " ",
            StandardLoggingConfiguration.minimumLoggingLevelOverrides.environmentName to "com.foo",
            StandardLoggingConfiguration.logFormat.environmentName to "xml",
        )

        val attempt = catchingFailures { StandardLoggingConfiguration(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            InvalidValue(setting = "logging.level.default"),
            InvalidValue(setting = "logging.levels"),
            InvalidValue(setting = "logging.format"),
        )
    }
}
