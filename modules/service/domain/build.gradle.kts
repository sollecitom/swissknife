plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.configurationDomain)
    api(projects.coreUtils)
    api(projects.readinessDomain)

    implementation(projects.loggerExtensions)

    testImplementation(projects.testUtils)
    testImplementation(projects.loggerTestUtils)
    testImplementation(projects.kotlinFailurePolicy)
}