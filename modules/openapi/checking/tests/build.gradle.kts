plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    testImplementation(projects.openapiCheckingTestUtils)
    testImplementation(projects.kotlinExtensions)
    testImplementation(projects.jsonUtils)
    testImplementation(projects.resourceUtils)
    testImplementation(projects.loggingStandardSlf4jConfiguration)
}