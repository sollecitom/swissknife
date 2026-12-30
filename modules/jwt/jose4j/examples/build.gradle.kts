plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    testImplementation(projects.jwtDomain)
    testImplementation(projects.jwtTestUtils)
    testImplementation(projects.jwtJose4jProcessor)
    testImplementation(projects.jwtJose4jIssuer)
    testImplementation(projects.jsonParsing)
    testRuntimeOnly(projects.loggerSlf4jAdapter)
}