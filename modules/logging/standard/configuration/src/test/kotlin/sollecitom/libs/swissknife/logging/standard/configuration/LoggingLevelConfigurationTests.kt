package sollecitom.libs.swissknife.logging.standard.configuration

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.messageContains
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class LoggingLevelConfigurationTests {

    @Test
    fun `configured overrides are trimmed, case-insensitive, and merged over the defaults`() {

        val environment = Environment.from("LOGGING_LEVELS" to " com.foo = debug , org.eclipse.jetty=error ")
        val defaults = mapOf("org.eclipse.jetty" to LoggingLevel.WARN, "org.apache.hc" to LoggingLevel.WARN)

        val customizer = StandardLoggingConfiguration(environment = environment, defaultMinimumLoggingLevelOverrides = defaults)

        assertThat(customizer.minimumLoggingLevelOverrides).isEqualTo(mapOf("org.eclipse.jetty" to LoggingLevel.ERROR, "org.apache.hc" to LoggingLevel.WARN, "com.foo" to LoggingLevel.DEBUG))
    }

    @Test
    fun `the default level is trimmed and case-insensitive`() {

        val environment = Environment.from("LOGGING_LEVEL_DEFAULT" to " warn ")

        val customizer = StandardLoggingConfiguration(environment = environment)

        assertThat(customizer.minimumLoggingLevel).isEqualTo(LoggingLevel.WARN)
    }

    @Test
    fun `the default level falls back to the caller's when the environment doesn't set it`() {

        val customizer = StandardLoggingConfiguration(environment = Environment.EMPTY, defaultMinimumLoggingLevel = LoggingLevel.DEBUG)

        assertThat(customizer.minimumLoggingLevel).isEqualTo(LoggingLevel.DEBUG)
    }

    @Test
    fun `an override without a level is refused, naming the setting`() {

        val environment = Environment.from(StandardLoggingConfiguration.minimumLoggingLevelOverrides.environmentName to "com.foo")

        val result = runCatching { StandardLoggingConfiguration(environment = environment) }

        assertThat(result).failedThrowing<IllegalArgumentException>().messageContains("invalid configuration value for 'logging.levels'")
    }

    @Test
    fun `every invalid setting is named at once`() {

        val environment = Environment.from("LOGGING_LEVEL_DEFAULT" to "loud", "LOGGING_FORMAT" to "xml")

        val result = runCatching { StandardLoggingConfiguration(environment = environment) }

        assertThat(result).failedThrowing<IllegalArgumentException>().messageContains("invalid configuration value for 'logging.level.default'")
        assertThat(result).failedThrowing<IllegalArgumentException>().messageContains("invalid configuration value for 'logging.format'")
    }
}
