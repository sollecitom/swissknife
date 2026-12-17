plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(projects.kotlinExtensions)
    api(projects.coreDomain)
    api(projects.configurationDomain)

    implementation(projects.loggerCore)

    testImplementation(projects.testUtils)
}