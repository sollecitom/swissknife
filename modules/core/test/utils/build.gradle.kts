plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.coreUtils)
    api(projects.testUtils)

    implementation(projects.loggerCore)
    implementation(projects.configurationDomain)
}