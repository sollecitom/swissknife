package sollecitom.libs.swissknife.logging.standard.configuration

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.KeyType
import sollecitom.libs.swissknife.logger.core.*
import sollecitom.libs.swissknife.logger.core.appender.PrintStreamAppender
import sollecitom.libs.swissknife.logger.core.defaults.DefaultFormatToString
import sollecitom.libs.swissknife.logger.json.formatter.DefaultFormatToJson
import java.util.Locale.ROOT

/** The standard logging settings, each declared with its default and meaning, and the customizer they make. */
object StandardLoggingConfiguration {

    /** The level a logger logs from unless an override names it, when nothing configures it. */
    val defaultMinimumLoggingLevel: LoggingLevel = LoggingLevel.INFO

    /** How log entries are written when nothing configures it. */
    val defaultLogFormat: LogFormat = LogFormat.PLAIN

    /** The level a logger logs from unless an override names it, such as `INFO` or `warn`; the environment variable is `LOGGING_LEVEL_DEFAULT`. */
    val minimumLoggingLevel: Key<LoggingLevel> = KeyType(::parseLoggingLevel).defaulted("logging.level.default", defaultMinimumLoggingLevel)

    /** The levels particular loggers log from, by logger name, merged over the default ones, such as `org.eclipse.jetty=WARN,com.acme=DEBUG`; the environment variable is `LOGGING_LEVELS`. */
    val minimumLoggingLevelOverrides: Key<Map<String, LoggingLevel>> = KeyType(::parseLoggingLevelOverrides).defaulted("logging.levels", emptyMap())

    /** How log entries are written, `plain` text or `json`, in any case; the environment variable is `LOGGING_FORMAT`. */
    val logFormat: Key<LogFormat> = KeyType(::parseLogFormat).defaulted("logging.format", defaultLogFormat)

    /**
     * The customizer the logging settings in [environment] make, each the environment doesn't set falling back to the default given here, the declared one unless the caller says otherwise.
     * Refuses, naming every problem at once, a value its setting doesn't accept, naming the setting without printing the value.
     */
    operator fun invoke(
        environment: Environment = processEnvironment(),
        defaultMinimumLoggingLevel: LoggingLevel = this.defaultMinimumLoggingLevel,
        defaultMinimumLoggingLevelOverrides: Map<String, LoggingLevel> = emptyMap(),
        defaultLogFormat: LogFormat = this.defaultLogFormat
    ): LoggingCustomizer {

        val problems = ConfigurationProblems()
        val minimumLoggingLevel = problems.collecting { minimumLoggingLevel.valueIn(environment, unlessSet = defaultMinimumLoggingLevel) }
        val minimumLoggingLevelOverrides = problems.collecting { minimumLoggingLevelOverrides(environment) }
        val logFormat = problems.collecting { logFormat.valueIn(environment, unlessSet = defaultLogFormat) }
        problems.refuseIfAny()
        return CombinedLoggingCustomizer(minimumLoggingLevel!!, defaultMinimumLoggingLevelOverrides + minimumLoggingLevelOverrides!!, logFormat!!.asFormattingFunction())
    }

    private fun <VALUE> Key<VALUE>.valueIn(environment: Environment, unlessSet: VALUE): VALUE = when {
        isSetIn(environment) -> this(environment)
        else -> unlessSet
    }

    private fun parseLoggingLevel(value: String): LoggingLevel = value.trim().uppercase(ROOT).let(LoggingLevel::valueOf)

    private fun parseLoggingLevelOverrides(value: String): Map<String, LoggingLevel> = value.split(",").map(String::trim).filter(String::isNotEmpty).associate { override ->
        val (name, level) = override.split("=").map(String::trim).also { require(it.size == 2) }
        name to parseLoggingLevel(level)
    }

    private fun parseLogFormat(value: String): LogFormat = value.trim().uppercase(ROOT).let(LogFormat::valueOf)

    private fun LogFormat.asFormattingFunction(): FormatLogEntry<String> = when (this) {
        LogFormat.PLAIN -> DefaultFormatToString
        LogFormat.JSON -> DefaultFormatToJson
    }

    // The process's own configuration: its JVM properties over its environment variables.
    private fun processEnvironment(): Environment = Environment.from(System.getProperties(), System.getenv())
}

private class CombinedLoggingCustomizer(override val minimumLoggingLevel: LoggingLevel, override val minimumLoggingLevelOverrides: Map<String, LoggingLevel>, override val format: FormatLogEntry<String>) : LoggingCustomizer {

    override fun invoke(customizer: LoggerFactory.Customizer) {
        with(customizer) {
            loggingFunction = loggingFunction {
                addAppender(PrintStreamAppender(maximumLevel = LoggingLevel.WARN, stream = System::out, format = format))
                addAppender(PrintStreamAppender(minimumLevel = LoggingLevel.ERROR, stream = System::err, format = format))
            }
            isEnabledForLoggerName = loggingLevelEnabler(defaultMinimumLoggingLevel = minimumLoggingLevel) {
                minimumLoggingLevelOverrides.forEach { (loggerName, minimumLoggingLevel) -> loggerName withMinimumLoggingLevel minimumLoggingLevel }
            }
        }
    }
}
