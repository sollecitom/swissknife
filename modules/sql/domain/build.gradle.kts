plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.configurationDomain)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
}