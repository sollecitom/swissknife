plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)

    implementation(projects.loggerCore)

    testImplementation(projects.testUtils)
    testImplementation(projects.coreTestUtils)
    testImplementation(projects.correlationCoreTestUtils)
}