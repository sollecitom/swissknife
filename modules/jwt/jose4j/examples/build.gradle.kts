plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    testImplementation(projects.jwtDomain)
    testImplementation(projects.jwtTestUtils)
    testImplementation(projects.jwtJose4jProcessor)
    testImplementation(projects.jwtJose4jIssuer)
    testRuntimeOnly(projects.loggingStandardTestConfiguration)
    testRuntimeOnly(projects.loggerSlf4jAdapter)
}