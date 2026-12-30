plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.jsonUtils)
    api(projects.pulsarUtils)

    implementation(projects.loggerCore)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.coreTestUtils)
    testImplementation(libs.pulsar.client.v5)
}