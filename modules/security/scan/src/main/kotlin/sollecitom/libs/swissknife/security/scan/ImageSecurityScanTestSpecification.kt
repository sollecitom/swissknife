package sollecitom.libs.swissknife.security.scan

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit.MINUTES
import sollecitom.libs.swissknife.logger.core.LoggingLevel
import sollecitom.libs.swissknife.logging.standard.configuration.configureLogging

@TestInstance(PER_CLASS)
interface ImageSecurityScanTestSpecification {

    @Test
    @Timeout(value = 20, unit = MINUTES)
    fun `the Docker image has no unacceptable vulnerabilities`() {

        configureLogging(defaultMinimumLoggingLevel = LoggingLevel.WARN)
        assertThatImage(imageUnderScan).hasNoUnacceptableVulnerabilities(severities = scanSeverities(System.getProperty("securityScan.severities")))
    }

    private val imageUnderScan: String get() = System.getProperty(IMAGE_NAME_PROPERTY) ?: error("$IMAGE_NAME_PROPERTY system property is required")

    private companion object {
        const val IMAGE_NAME_PROPERTY = "securityScan.imageName"
    }
}


internal fun scanSeverities(value: String?): Set<Severity> =
    value?.split(',')?.map { Severity.valueOf(it.trim().uppercase()) }?.toSet() ?: setOf(Severity.HIGH, Severity.CRITICAL)
