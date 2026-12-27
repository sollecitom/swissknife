plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.serviceDomain)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
}
