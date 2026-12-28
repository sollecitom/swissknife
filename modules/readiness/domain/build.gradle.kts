plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)

    testImplementation(projects.testUtils)
    testImplementation(projects.loggerTestUtils)
}