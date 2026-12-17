plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.pulsarUtils)
    api(projects.coreDomain)
    implementation(projects.loggerCore)
    implementation(projects.kotlinExtensions)
    testImplementation(projects.coreTestUtils)
    api(projects.messagingDomain)

    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.messagingTestUtils)
    testImplementation(projects.testUtils)
}