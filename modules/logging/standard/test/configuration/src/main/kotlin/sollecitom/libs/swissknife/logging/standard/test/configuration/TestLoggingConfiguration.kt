package sollecitom.libs.swissknife.logging.standard.test.configuration

import org.junit.platform.launcher.LauncherSession
import org.junit.platform.launcher.LauncherSessionListener
import sollecitom.libs.swissknife.logging.standard.configuration.configureLogging

/**
 * Configures the standard logging once per test JVM, before any test runs, so no test needs to change the process-wide logging configuration.
 * The JUnit Platform loads it as a service provider wherever this module is on a test runtime classpath: add it with `testRuntimeOnly`, or the runtime-only configuration of another test source set.
 * The standard logging environment variables, or system properties of the same names, still override its levels and format.
 */
class TestLoggingConfiguration : LauncherSessionListener {

    override fun launcherSessionOpened(session: LauncherSession) {

        configureLogging()
    }

    companion object
}
