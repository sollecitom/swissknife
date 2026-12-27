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

/**
 * The standard logging settings, each declared with the default it takes when nothing sets it, and the customizer they make.
 * A value a setting doesn't accept is refused, naming the setting without printing the value; that includes an empty level, which never means the default.
 */
object StandardLoggingConfiguration {

    /** The level a logger logs from, unless an override names it, when nothing configures it. */
    val defaultMinimumLoggingLevel: LoggingLevel = LoggingLevel.INFO

    /**
     * The levels particular loggers log from when nothing configures them: chatty third-party libraries quietened, under the logger names they really use.
     * Pulsar's client implementation logs only errors, under its unshaded package and the package the shaded client artifacts relocate it to.
     */
    val defaultMinimumLoggingLevelOverrides: Map<String, LoggingLevel> = mapOf(
        "org.eclipse.jetty" to LoggingLevel.WARN,
        "org.apache.hc" to LoggingLevel.WARN,
        PULSAR_CLIENT_IMPLEMENTATION_PACKAGE to LoggingLevel.ERROR,
        PULSAR_SHADED_CLIENT_IMPLEMENTATION_PACKAGE to LoggingLevel.ERROR,
    )

    /** How log entries are written when nothing configures it. */
    val defaultLogFormat: LogFormat = LogFormat.PLAIN

    /** The level a logger logs from unless an override names it, such as `INFO` or `warn`; the environment variable is `LOGGING_LEVEL_DEFAULT`. */
    val minimumLoggingLevel: Key<LoggingLevel> = KeyType(::parseLoggingLevel).defaulted("logging.level.default", defaultMinimumLoggingLevel)

    /** The levels particular loggers log from, by logger name, such as `org.eclipse.jetty=WARN,com.acme=DEBUG`, each over the [defaultMinimumLoggingLevelOverrides]; the environment variable is `LOGGING_LEVELS`. */
    val minimumLoggingLevelOverrides: Key<Map<String, LoggingLevel>> = KeyType { value -> defaultMinimumLoggingLevelOverrides + parseLoggingLevelOverrides(value) }.defaulted("logging.levels", defaultMinimumLoggingLevelOverrides)

    /** How log entries are written, `plain` text or `json` (a [LogFormat]'s [LogFormat.configurationValue]), in any case; the environment variable is `LOGGING_FORMAT`. */
    val logFormat: Key<LogFormat> = KeyType(::parseLogFormat).defaulted("logging.format", defaultLogFormat)

    /** The customizer the logging settings in [environment] make, refusing, every problem at once, a value a setting doesn't accept. */
    operator fun invoke(environment: Environment): LoggingCustomizer {

        val problems = ConfigurationProblems()
        val minimumLoggingLevel = problems.collecting { minimumLoggingLevel(environment) }
        val minimumLoggingLevelOverrides = problems.collecting { minimumLoggingLevelOverrides(environment) }
        val logFormat = problems.collecting { logFormat(environment) }
        problems.reportAndRefuseIfAny()
        return CombinedLoggingCustomizer(minimumLoggingLevel!!, minimumLoggingLevelOverrides!!, logFormat!!.asFormattingFunction())
    }

    /** The customizer the logging settings of this process make: its JVM properties over its environment variables. */
    fun fromProcessEnvironment(): LoggingCustomizer = invoke(Environment.from(System.getProperties(), System.getenv()))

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
}

// The Pulsar client's implementation, as packaged in the unshaded client artifacts.
private const val PULSAR_CLIENT_IMPLEMENTATION_PACKAGE = "org.apache.pulsar.client.impl"

// The same implementation as packaged in the shaded client artifacts, such as `pulsar-client-admin`, which relocate the client's own classes; their loggers are named after the relocated classes.
private const val PULSAR_SHADED_CLIENT_IMPLEMENTATION_PACKAGE = "org.apache.pulsar.shade.$PULSAR_CLIENT_IMPLEMENTATION_PACKAGE"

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
