package sollecitom.libs.swissknife.logging.standard.configuration

import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LoggerFactory
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.configuration.domain.Environment

/** Configures [loggerFactory] with the standard logging, reading the standard logging settings from the process's JVM properties and environment variables over the levels given here. */
fun configureLogging(defaultMinimumLoggingLevel: LoggingLevel = StandardLoggingConfiguration.defaultMinimumLoggingLevel, minimumLoggingLevelOverrides: Map<String, LoggingLevel> = defaultMinimumLoggingLevelOverrides, loggerFactory: LoggerFactory = JvmLoggerFactory) {

    StandardLoggingConfiguration(defaultMinimumLoggingLevel = defaultMinimumLoggingLevel, defaultMinimumLoggingLevelOverrides = minimumLoggingLevelOverrides).applyTo(loggerFactory)
}

/** Configures [loggerFactory] with the standard logging, reading the standard logging settings from [environment] over the default levels. */
fun configureLogging(environment: Environment, loggerFactory: LoggerFactory = JvmLoggerFactory) {

    StandardLoggingConfiguration(environment = environment, defaultMinimumLoggingLevelOverrides = defaultMinimumLoggingLevelOverrides).applyTo(loggerFactory)
}

fun configureLogging(log: Log) = JvmLoggerFactory.configure { loggingFunction = log }

private val defaultMinimumLoggingLevelOverrides = mapOf(
    "org.eclipse.jetty" to LoggingLevel.WARN,
    "org.apache.hc" to LoggingLevel.WARN,
    PULSAR_CLIENT_IMPLEMENTATION_PACKAGE to LoggingLevel.ERROR,
    PULSAR_SHADED_CLIENT_IMPLEMENTATION_PACKAGE to LoggingLevel.ERROR
)

// The Pulsar client's implementation, as packaged in the unshaded client artifacts.
private const val PULSAR_CLIENT_IMPLEMENTATION_PACKAGE = "org.apache.pulsar.client.impl"
// The same implementation as packaged in the shaded client artifacts, such as `pulsar-client-admin`, which relocate the client's own classes; their loggers are named after the relocated classes.
private const val PULSAR_SHADED_CLIENT_IMPLEMENTATION_PACKAGE = "org.apache.pulsar.shade.$PULSAR_CLIENT_IMPLEMENTATION_PACKAGE"
