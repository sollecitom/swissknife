package sollecitom.libs.swissknife.logging.standard.configuration

import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.logger.core.JvmLoggerFactory
import sollecitom.libs.swissknife.logger.core.Log
import sollecitom.libs.swissknife.logger.core.LoggerFactory

/** Configures [loggerFactory] with the standard logging, reading its settings from this process's JVM properties and environment variables. */
fun configureLogging(loggerFactory: LoggerFactory = JvmLoggerFactory) {

    StandardLoggingConfiguration.fromProcessEnvironment().applyTo(loggerFactory)
}

/** Configures [loggerFactory] with the standard logging, reading its settings from [environment]. */
fun configureLogging(environment: Environment, loggerFactory: LoggerFactory = JvmLoggerFactory) {

    StandardLoggingConfiguration(environment).applyTo(loggerFactory)
}

fun configureLogging(log: Log) = JvmLoggerFactory.configure { loggingFunction = log }
