package sollecitom.libs.swissknife.security.scan

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.prop
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.assertThrows
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.File

@TestInstance(PER_CLASS)
class TrivyImageScannerTests {

    @Test
    fun `attempting to read a maximum number of attempts that isn't a whole number`() {

        val environment = Environment.from("securityScan.maximumAttempts" to "three")

        val attempt = catchingFailures { TrivyImageScanner.maximumAttemptsIn(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(InvalidValue(setting = "securityScan.maximumAttempts"))
    }

    @Test
    fun `attempting to read a maximum number of attempts below one`() {

        val environment = Environment.from("securityScan.maximumAttempts" to "0")

        val attempt = catchingFailures { TrivyImageScanner.maximumAttemptsIn(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "securityScan.maximumAttempts", value = "0", accepts = "at least 1 and at most ${Int.MAX_VALUE}"))
    }

    @Test
    fun `a bare repository exports latest only even when the registry has a port`() {
        for (repository in listOf("service", "ghcr.io/example/service", "localhost:5000/example/service")) {
            assertThat(TrivyImageScanner.archiveReference(repository)).isEqualTo("$repository:latest")
        }
    }

    @Test
    fun `an explicit tag or digest selects that exact image`() {
        val repository = "localhost:5000/example/service"
        val digest = "a".repeat(64)
        for (reference in listOf("$repository:build-23", "$repository@sha256:$digest")) {
            assertThat(TrivyImageScanner.archiveReference(reference)).isEqualTo(reference)
        }
    }

    @Test
    fun `retrying a multi-image archive cannot change its contents`() {
        val output = "unable to open /tmp/service-image.tar as a Docker image: tarball must contain only a single image to be used with tarball.Image"
        assertThat(TrivyImageScanner.isWorthRetrying(output)).isFalse()
    }

    @Test
    fun `invalid report structures fail the scan`() {
        for (body in listOf("{}", "[false]", """[{"Target":"a","Vulnerabilities":"bad"}]""", """[{"Target":"a","Vulnerabilities":[false]}]""")) {
            assertThrows<TrivyScanFailed> { TrivyImageScanner.parseReport("""{"SchemaVersion":2,"Results":$body}""", "example", "trivy") }
        }
    }

    @Test
    fun `the scan applies the configured severity policy`() {
        assertThat(scanSeverities("MEDIUM,HIGH")).isEqualTo(setOf(Severity.MEDIUM, Severity.HIGH))
        assertThrows<IllegalArgumentException> { scanSeverities("INVALID") }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Retrying {

        @Test
        fun `a truncated database download is retried`() {

            // The failure that makes the scan flaky: Trivy aborts part-way through fetching the Java DB.
            val output = """
                2026-08-14T08:54:28Z	INFO	[javadb] Downloading artifact...	repo="mirror.gcr.io/aquasec/trivy-java-db:1"
                2026-08-14T08:55:07Z	FATAL	Fatal error	run error: Unable to initialize the Java DB: Java DB update failed: OCI artifact error: failed to download Java DB: oci download error: copy error: unexpected EOF
            """.trimIndent()

            assertThat(TrivyImageScanner.isWorthRetrying(output)).isTrue()
        }

        @Test
        fun `a missing image is not retried`() {

            // Not transient: retrying only multiplies the wait before reporting the same real error.
            val output = """
                2026-08-14T08:51:07Z	FATAL	Fatal error	run error: image scan error: unable to find the specified image "ghcr.io/example/service:latest" in ["docker" "containerd" "podman" "remote"]
            """.trimIndent()

            assertThat(TrivyImageScanner.isWorthRetrying(output)).isFalse()
        }

        @Test
        fun `an empty output is retried`() {

            assertThat(TrivyImageScanner.isWorthRetrying("")).isTrue()
        }

        @Test
        fun `a failure not worth retrying gives up after a single attempt`() {

            val failure = Attempt.Failed(IllegalStateException("missing image"), output = "no such image")

            val outcome = attemptWithRetries<String>(maximumAttempts = 3, isWorthRetrying = { false }, beforeRetry = { _, _ -> }) { failure }

            assertThat(outcome).isEqualTo(RetryOutcome.GaveUp(attempts = 1, lastFailure = failure))
        }

        @Test
        fun `a failure worth retrying is retried until the attempts run out`() {

            val failure = Attempt.Failed(IllegalStateException("truncated download"), output = "unexpected EOF")
            val attemptsLeftBeforeEachRetry = mutableListOf<Int>()

            val outcome = attemptWithRetries<String>(maximumAttempts = 3, isWorthRetrying = { true }, beforeRetry = { _, attemptsLeft -> attemptsLeftBeforeEachRetry += attemptsLeft }) { failure }

            assertThat(outcome).isEqualTo(RetryOutcome.GaveUp(attempts = 3, lastFailure = failure))
            assertThat(attemptsLeftBeforeEachRetry).isEqualTo(listOf(2, 1))
        }

        @Test
        fun `a retried attempt that succeeds yields its value`() {

            val outcomes = ArrayDeque(listOf(Attempt.Failed(IllegalStateException("truncated download"), output = "unexpected EOF"), Attempt.Succeeded("report")))

            val outcome = attemptWithRetries(maximumAttempts = 3, isWorthRetrying = { true }, beforeRetry = { _, _ -> }) { outcomes.removeFirst() }

            assertThat(outcome).isEqualTo(RetryOutcome.Succeeded("report"))
        }

        @Test
        fun `at least one attempt is required`() {

            assertThrows<IllegalArgumentException> { TrivyImageScanner.scan(imageName = "example:latest", maximumAttempts = 0) }
        }
    }

    // Each test passes system properties of its own, so none changes the process-wide ones.
    @Nested
    @TestInstance(PER_CLASS)
    inner class CacheDirectory {

        @Test
        fun `defaults to the conventional Trivy cache location`() {

            val systemProperties = mapOf("user.home" to "/home/someone")

            val cacheDirectory = TrivyImageScanner.defaultCacheDirectory(systemProperty = systemProperties::get)

            assertThat(cacheDirectory).isEqualTo(File("/home/someone", ".cache/trivy"))
        }

        @Test
        fun `can be overridden with a system property`() {

            val systemProperties = mapOf("user.home" to "/home/someone", TrivyImageScanner.CACHE_DIRECTORY_PROPERTY to "/tmp/a-custom-trivy-cache")

            val cacheDirectory = TrivyImageScanner.defaultCacheDirectory(systemProperty = systemProperties::get)

            assertThat(cacheDirectory).isEqualTo(File("/tmp/a-custom-trivy-cache"))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ParsingTrivyOutput {

        @Test
        fun `extracts vulnerabilities from a report`() {

            val vulnerabilities = TrivyImageScanner.parseVulnerabilities(reportWithOneVulnerability)

            assertThat(vulnerabilities).hasSize(1)
            val vulnerability = vulnerabilities.single()
            assertThat(vulnerability::id).isEqualTo("CVE-2026-12345")
            assertThat(vulnerability::packageName).isEqualTo("openssl")
            assertThat(vulnerability::installedVersion).isEqualTo("3.0.1")
            assertThat(vulnerability::fixedVersion).isEqualTo("3.0.2")
            assertThat(vulnerability::severity).isEqualTo(Severity.CRITICAL)
            assertThat(vulnerability::target).isEqualTo("ubuntu (24.04)")
            assertThat(vulnerability::targetClass).isEqualTo("os-pkgs")
        }

        @Test
        fun `ignores the log lines Trivy interleaves with the JSON`() {

            // Testcontainers merges stdout and stderr, so the JSON arrives surrounded by log output.
            val output = "INFO\t[vulndb] Downloading vulnerability DB...\n$reportWithOneVulnerability\nINFO\tdone"

            assertThat(TrivyImageScanner.parseVulnerabilities(output)).hasSize(1)
        }

        @Test
        fun `returns nothing when a result has no vulnerabilities`() {

            val output = """{"Results":[{"Target":"ubuntu (24.04)","Class":"os-pkgs"}]}"""

            assertThat(TrivyImageScanner.parseVulnerabilities(output)).isEmpty()
        }

        @Test
        fun `returns nothing when there is no JSON at all`() {

            assertThat(TrivyImageScanner.parseVulnerabilities("FATAL something went wrong")).isEmpty()
        }

        @Test
        fun `a report that isn't standard JSON fails instead of reporting the image as clean`() {

            assertThrows<TrivyScanFailed> { TrivyImageScanner.parseReport("""{"SchemaVersion":2,"Results":[],}""", "example:latest", "aquasec/trivy:0.73.0") }
        }

        @Test
        fun `an unreadable report fails instead of reporting the image as clean`() {

            // Regression: truncated output used to parse as zero vulnerabilities, silently passing the security
            // gate for an image that was never actually scanned.
            assertThrows<TrivyScanFailed> { TrivyImageScanner.parseReport("FATAL something went wrong", "example:latest", "aquasec/trivy:0.73.0") }
        }

        @Test
        fun `a truncated report fails rather than under-reporting`() {

            val truncated = reportWithOneVulnerability.substring(0, reportWithOneVulnerability.length / 2)

            assertThrows<TrivyScanFailed> { TrivyImageScanner.parseReport(truncated, "example:latest", "aquasec/trivy:0.73.0") }
        }

        @Test
        fun `a genuinely clean report is not treated as a failure`() {

            // Trivy omits "Results" when there is nothing to report, which must stay distinguishable from
            // output it could not read at all.
            val clean = """{"SchemaVersion":2,"ArtifactName":"example:latest","ArtifactType":"container_image"}"""

            assertThat(TrivyImageScanner.parseReport(clean, "example:latest", "aquasec/trivy:0.73.0")).isEmpty()
        }

        @Test
        fun `a report listing no vulnerabilities is not treated as a failure`() {

            val clean = """{"SchemaVersion":2,"Results":[{"Target":"ubuntu (24.04)","Class":"os-pkgs"}]}"""

            assertThat(TrivyImageScanner.parseReport(clean, "example:latest", "aquasec/trivy:0.73.0")).isEmpty()
        }

        @Test
        fun `an unknown severity does not fail the parse`() {

            val output = reportWithOneVulnerability.replace("\"CRITICAL\"", "\"NOT_A_SEVERITY\"")

            assertThat(TrivyImageScanner.parseVulnerabilities(output).single()::severity).isEqualTo(Severity.UNKNOWN)
        }

        @Test
        fun `a missing fixed version is null`() {

            val output = reportWithOneVulnerability.replace("\"FixedVersion\": \"3.0.2\",", "")

            assertThat(TrivyImageScanner.parseVulnerabilities(output).single()::fixedVersion).isNull()
        }

        private val reportWithOneVulnerability = """
            {
              "Results": [
                {
                  "Target": "ubuntu (24.04)",
                  "Class": "os-pkgs",
                  "Vulnerabilities": [
                    {
                      "VulnerabilityID": "CVE-2026-12345",
                      "PkgName": "openssl",
                      "InstalledVersion": "3.0.1",
                      "FixedVersion": "3.0.2",
                      "Severity": "CRITICAL",
                      "Title": "a serious problem"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class Failures {

        @Test
        fun `the error explains what failed and includes the Trivy output`() {

            val failure = TrivyScanFailed(imageName = "example:latest", trivyImage = "aquasec/trivy:0.73.0", attempts = 3, output = "FATAL unexpected EOF", cause = null)

            assertThat(failure.message!!).contains("example:latest")
            assertThat(failure.message!!).contains("aquasec/trivy:0.73.0")
            assertThat(failure.message!!).contains("3 attempt(s)")
            assertThat(failure.message!!).contains("FATAL unexpected EOF")
        }

        @Test
        fun `the error is explicit when no output was captured`() {

            val failure = TrivyScanFailed(imageName = "example:latest", trivyImage = "aquasec/trivy:0.73.0", attempts = 1, output = "", cause = null)

            assertThat(failure.message!!).contains("<no output captured>")
        }
    }
}
