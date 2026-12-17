plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.webApiUtils)

    implementation(projects.openapiProvider)

    testImplementation(projects.testUtils)
}
