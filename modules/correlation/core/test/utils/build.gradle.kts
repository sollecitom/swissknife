plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.correlationCoreDomain)
    api(projects.coreUtils)
    api(projects.testUtils)

    implementation(projects.kotlinExtensions)
    implementation(projects.coreTestUtils)
    testImplementation(projects.kotlinFailurePolicy)
}