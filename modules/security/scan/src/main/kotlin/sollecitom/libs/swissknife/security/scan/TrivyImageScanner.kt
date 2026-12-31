package sollecitom.libs.swissknife.security.scan

import org.json.JSONException
import org.json.JSONObject
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.BindMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.output.OutputFrame
import org.testcontainers.containers.output.ToStringConsumer
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy
import org.testcontainers.images.builder.Transferable
import org.testcontainers.utility.DockerImageName
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.json.parsing.parseLeadingValue
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import java.io.File
import java.time.Duration

/** Raised when Trivy could not complete a scan, as opposed to completing one that found vulnerabilities. */
class TrivyScanFailed(imageName: String, trivyImage: String, attempts: Int, val output: String, cause: Throwable?) :
    IllegalStateException("$trivyImage failed to scan '$imageName' after $attempts attempt(s). Trivy output:\n${output.ifBlank { "<no output captured>" }}", cause)

/** Scans Docker images for vulnerabilities using Trivy running as a container via Testcontainers. */
object TrivyImageScanner {

    private const val DEFAULT_TRIVY_IMAGE = "aquasec/trivy"
    private const val DEFAULT_TRIVY_VERSION = "0.77.0"
    private const val DEFAULT_TRIVY_DIGEST = "sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36"
    private const val ARCHIVE_PATH = "/tmp/service-image.tar"

    /** Trivy's cache directory inside the container: the vulnerability DB and the Java DB both live here. */
    private const val CONTAINER_CACHE_DIRECTORY = "/root/.cache/trivy"

    private const val DEFAULT_MAXIMUM_ATTEMPTS = 3
    // The system property naming the host directory that keeps Trivy's DB cache across runs.
    internal const val CACHE_DIRECTORY_PROPERTY = "securityScan.cacheDirectory"
    private val DELAY_BETWEEN_ATTEMPTS: Duration = Duration.ofSeconds(5)
    private val maximumAttemptsKey = EnvironmentKey.int().defaulted("securityScan.maximumAttempts", DEFAULT_MAXIMUM_ATTEMPTS)

    // The number of attempts [environment] sets, refusing a value that isn't a whole number of at least 1 rather than silently using the default.
    internal fun maximumAttemptsIn(environment: Environment): Int {

        val problems = ConfigurationProblems()
        val maximumAttempts = problems.within(maximumAttemptsKey, environment, accepted = 1..Int.MAX_VALUE)
        problems.reportAndRefuseIfAny()
        return maximumAttempts!!
    }

    /**
     * Scans the given Docker [imageName] for vulnerabilities at or above the specified [severities].
     * Trivy reads a read-only image export. The scanner has no access to the host Docker socket.
     *
     * Trivy downloads its vulnerability DB and Java DB on every run unless they are cached, and those downloads
     * dominate the runtime and fail intermittently (typically `unexpected EOF` part-way through the Java DB).
     * [cacheDirectory] is therefore mounted as Trivy's cache so the DBs are fetched once and reused, and a scan
     * that fails anyway is retried up to [maximumAttempts] times.
     *
     * @param imageName the Docker image to scan (must be available locally)
     * @param severities which severity levels to report (default: CRITICAL, HIGH)
     * @param trivyIgnoreContent optional .trivyignore content (one CVE ID per line) for suppressing known issues
     * @param trivyVersion Trivy image version to use (default: [DEFAULT_TRIVY_VERSION])
     * @param cacheDirectory host directory holding Trivy's DB cache across runs
     * @param maximumAttempts how many times to run Trivy before giving up
     * @return list of vulnerabilities found
     * @throws TrivyScanFailed when Trivy could not complete the scan
     */
    fun scan(
        imageName: String,
        severities: Set<Severity> = setOf(Severity.CRITICAL, Severity.HIGH),
        trivyIgnoreContent: String? = null,
        trivyVersion: String = System.getProperty("securityScan.trivyVersion") ?: DEFAULT_TRIVY_VERSION,
        cacheDirectory: File = defaultCacheDirectory(),
        maximumAttempts: Int = maximumAttemptsIn(Environment.from(System.getProperties(), emptyMap()))
    ): List<Vulnerability> {

        require(maximumAttempts >= 1) { "maximumAttempts must be >= 1 but was $maximumAttempts" }
        cacheDirectory.mkdirs()

        val severityArg = severities.joinToString(",") { it.name }
        val command = buildList {
            add("image")
            add("--format"); add("json")
            add("--severity"); add(severityArg)
            add("--no-progress")
            if (trivyIgnoreContent != null) {
                add("--ignorefile"); add("/tmp/.trivyignore")
            }
            add("--input"); add(ARCHIVE_PATH)
        }

        val trivyImage = when (trivyVersion) {
            DEFAULT_TRIVY_VERSION -> "$DEFAULT_TRIVY_IMAGE@$DEFAULT_TRIVY_DIGEST"
            else -> "$DEFAULT_TRIVY_IMAGE:$trivyVersion"
        }
        val archive = java.nio.file.Files.createTempFile("security-scan-", ".tar").toFile()
        try {
            DockerClientFactory.instance().client().saveImageCmd(archiveReference(imageName)).exec().use { input ->
                archive.outputStream().use { output -> input.copyTo(output) }
            }
            val outcome = attemptWithRetries(
                maximumAttempts = maximumAttempts,
                // Retrying the same archive cannot fix a missing image or multiple image entries.
                isWorthRetrying = { failed -> isWorthRetrying(failed.output) },
                beforeRetry = { failed, attemptsLeft ->
                    println("Trivy scan of '$imageName' failed (${failureSummary(failed)}); retrying, $attemptsLeft attempt(s) left.")
                    System.out.flush()
                    Thread.sleep(DELAY_BETWEEN_ATTEMPTS.toMillis())
                },
            ) { scanOnce(archive, imageName, trivyImage, command, cacheDirectory, trivyIgnoreContent) }
            return when (outcome) {
                is RetryOutcome.Succeeded -> outcome.value
                is RetryOutcome.GaveUp -> throw TrivyScanFailed(imageName, trivyImage, outcome.attempts, outcome.lastFailure.output, outcome.lastFailure.cause)
            }
        } finally {
            java.nio.file.Files.deleteIfExists(archive.toPath())
        }
    }

    private fun scanOnce(archive: File, imageName: String, trivyImage: String, command: List<String>, cacheDirectory: File, trivyIgnoreContent: String?): Attempt<List<Vulnerability>> {

        val outputConsumer = ToStringConsumer()
        val container = newContainer(archive, trivyImage, command, cacheDirectory, trivyIgnoreContent, outputConsumer)
        return attemptReleasing(release = container::stop, onReleaseFailure = { failure -> reportStopFailure(imageName, failure) }) {
            catchingFailures {
                container.start()
                reportOutput(container, outputConsumer).let { parseReport(it, imageName, trivyImage) }.let { Attempt.Succeeded(it) }
            }.exceptionsOnly().getOrElse { failure -> Attempt.Failed(cause = failure as Exception, output = capturedOutput(container, outputConsumer)) }
        }
    }

    private fun reportStopFailure(imageName: String, failure: Throwable) {

        println("Couldn't stop the Trivy container after scanning '$imageName' ($failure); Testcontainers removes it when this JVM exits.")
        System.out.flush()
    }

    /**
     * Defaults to Trivy's own conventional cache location, so a Trivy installed on the host shares the DBs with
     * the containerised one instead of each maintaining a separate multi-hundred-megabyte copy.
     * [systemProperty] reads a JVM system property by name, so tests can pass their own instead of changing the process-wide ones.
     */
    internal fun defaultCacheDirectory(systemProperty: (String) -> String? = System::getProperty): File = systemProperty(CACHE_DIRECTORY_PROPERTY)?.let(::File)
        ?: File(systemProperty("user.home"), ".cache/trivy")

    private fun newContainer(archive: File, trivyImage: String, command: List<String>, cacheDirectory: File, trivyIgnoreContent: String?, outputConsumer: ToStringConsumer) = GenericContainer(trivyImage).apply {
        withCommand(*command.toTypedArray())
        // Bound, not copied, though Testcontainers deprecates withFileSystemBind for withCopyToContainer: a copy can't carry Trivy's DB updates back to the host cache,
        // and copying the image archive in would add a full copy of the image to every scan.
        withFileSystemBind(archive.absolutePath, ARCHIVE_PATH, BindMode.READ_ONLY)
        withFileSystemBind(cacheDirectory.absolutePath, CONTAINER_CACHE_DIRECTORY, BindMode.READ_WRITE)
        withStartupCheckStrategy(OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(5)))
        withLogConsumer(outputConsumer)
        if (trivyIgnoreContent != null) {
            trivyIgnoreContent.toByteArray().let { Transferable.of(it) }.let { withCopyToContainer(it, "/tmp/.trivyignore") }
        }
    }

    /**
     * Reads the report from the exited container's STDOUT.
     *
     * Fetched synchronously rather than taken from the streamed log consumer, which can still be mid-delivery
     * when the container exits and would then yield truncated JSON. STDOUT alone also keeps Trivy's progress
     * logging, which goes to STDERR, from landing in the middle of the JSON.
     */
    private fun reportOutput(container: GenericContainer<*>, outputConsumer: ToStringConsumer): String {
        val standardOutput = catchingFailures { container.getLogs(OutputFrame.OutputType.STDOUT) }.getOrDefault("")
        return standardOutput.ifBlank { catchingFailures { outputConsumer.toUtf8String() }.getOrDefault("") }
    }

    /** The diagnostic counterpart of [reportOutput]: everything the container emitted, for failure messages. */
    private fun capturedOutput(container: GenericContainer<*>, outputConsumer: ToStringConsumer): String {
        val streamed = catchingFailures { outputConsumer.toUtf8String() }.getOrDefault("")
        return streamed.ifBlank { catchingFailures { container.logs }.getOrDefault("") }
    }

    /**
     * Turns Trivy's report into findings, failing when the report cannot be read at all.
     *
     * A scanner that cannot parse its own output must not report an image as clean: that is a silent false pass
     * on a security gate. Only a report that genuinely lists no vulnerabilities yields an empty result.
     */
    internal fun parseReport(output: String, imageName: String, trivyImage: String): List<Vulnerability> {
        return catchingFailures {
            val report = requireNotNull(extractJson(output)) { "Missing Trivy report" }
            require(report.get("SchemaVersion") == 2) { "Unsupported Trivy schema" }
            System.getProperty("securityScan.imageId")?.let { expected ->
                require(report.getJSONObject("Metadata").getString("ImageID") == expected) {
                    "Scanned image does not match the Jib build of $imageName"
                }
            }
            if (!report.has("Results")) {
                require(report.getString("ArtifactName").isNotBlank() && report.getString("ArtifactType") == "container_image")
                emptyList()
            } else readResults(report)
        }.exceptionsOnly().getOrElse { failure -> throw TrivyScanFailed(imageName, trivyImage, attempts = 1, output = output, cause = failure) }
    }

    // Docker save interprets a bare repository as all tags. Trivy requires one image per archive.
    internal fun archiveReference(imageName: String): String = DockerImageName.parse(imageName).asCanonicalNameString()

    internal fun isWorthRetrying(output: String) =
        !output.contains("unable to find the specified image") &&
            !output.contains("tarball must contain only a single image")

    // A cause without a message reads as its class alone, as description() falls back to the class name.
    private fun failureSummary(failed: Attempt.Failed) = failed.output.lastMeaningfulLine() ?: "no Trivy output; ${failed.cause.javaClass.simpleName}" + (failed.cause.description().takeUnless { it == failed.cause.javaClass.name }?.let { ": ${it.take(200)}" } ?: "")

    private fun String.lastMeaningfulLine() = lineSequence().map(String::trim).filter(String::isNotEmpty).let { lines -> lines.lastOrNull { "FATAL" in it } ?: lines.lastOrNull() }?.take(200)

    internal fun parseVulnerabilities(output: String): List<Vulnerability> {

        // Testcontainers captures stdout and stderr together. Trivy outputs JSON to stdout
        // and log/progress messages to stderr. We need to extract just the JSON object.
        // Trivy's JSON format wraps results in {"Results": [...]}, so find the last top-level JSON object.
        return readResults(extractJson(output) ?: return emptyList())
    }

    private fun readResults(report: JSONObject): List<Vulnerability> {
        val results = report.getJSONArray("Results")

        val vulnerabilities = mutableListOf<Vulnerability>()
        for (i in 0 until results.length()) {
            val result = results.getJSONObject(i)
            val target = result.getString("Target")
            val targetClass = result.optString("Class", "unknown")
            val vulns = if (result.has("Vulnerabilities")) result.getJSONArray("Vulnerabilities") else continue
            for (j in 0 until vulns.length()) {
                val vuln = vulns.getJSONObject(j)
                vulnerabilities.add(
                    Vulnerability(
                        id = vuln.getString("VulnerabilityID"),
                        packageName = vuln.getString("PkgName"),
                        installedVersion = vuln.getString("InstalledVersion"),
                        fixedVersion = vuln.optString("FixedVersion", null),
                        severity = vuln.getString("Severity").let { name -> Severity.entries.find { it.name == name } ?: Severity.UNKNOWN },
                        title = vuln.optString("Title", "No description"),
                        target = target,
                        targetClass = targetClass
                    )
                )
            }
        }
        return vulnerabilities
    }

    private fun extractJson(output: String): JSONObject? {
        // Find the JSON object by looking for balanced braces starting from the first {
        // that parses and looks like a Trivy report. "Results" is absent from a report with nothing to report,
        // so "SchemaVersion" also identifies one — otherwise a clean scan would look like unreadable output.
        var index = 0
        while (index < output.length) {
            val braceStart = output.indexOf('{', index)
            if (braceStart == -1) return null
            val candidate = output.substring(braceStart)
            try {
                val json = JSONObject.parseLeadingValue(candidate)
                if (json.has("Results") || json.has("SchemaVersion")) return json
            } catch (_: JSONException) {
                // Not valid JSON starting here, try next {
            }
            index = braceStart + 1
        }
        return null
    }
}
