plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.correlationCoreDomain)
    api(projects.kotlinExtensions)
    api(projects.coreUtils)
    api(projects.loggerCore)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}