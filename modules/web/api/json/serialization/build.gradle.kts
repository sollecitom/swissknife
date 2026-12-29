plugins {
    id("sollecitom.kotlin-shared-http-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.webApiDomain)
    api(projects.jsonUtils)

    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.testUtils)
    testImplementation(projects.webApiTestUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
