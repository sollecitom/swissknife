plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    testImplementation(projects.cryptographyImplementationBouncyCastle)
    api(projects.protectedValueDomain)
    api(projects.cryptographyDomain)

    testImplementation(projects.correlationCoreTestUtils)
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}