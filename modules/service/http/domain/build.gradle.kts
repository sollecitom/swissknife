plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.serviceDomain)
    api(projects.webApiDomain)
    api(projects.openapiProvider)

    implementation(projects.webOpenapiUtils)

    testImplementation(projects.testUtils)
}
