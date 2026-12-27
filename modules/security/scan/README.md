# Security Scan

Docker image vulnerability scanning using Trivy (via Docker). Provides `assertThatImage(imageName).hasNoUnacceptableVulnerabilities()` for use in security scan tests.

Requires Docker to be running. Trivy runs as a container — no host installation needed. Supports CVE suppression via `.trivyignore` content and configurable severity thresholds. When the `securityScan.staleAcceptedVulnerabilitiesFile` system property is set (the Gradle `securityScan` convention sets it), accepted CVEs the image no longer has are written there, one per line.

Logging in a scan is configured once per test JVM by `logging-standard-test-configuration`, which this module brings at runtime, at the standard default level. The scan never changes it. For a quieter scan, set `LOGGING_LEVEL_DEFAULT` (for example to `WARN`) as an environment variable or system property of the scan's Gradle task.
