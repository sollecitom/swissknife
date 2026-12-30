plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.avroSerializationUtils)
    api(projects.pulsarUtils)

    implementation(projects.loggerCore)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.coreTestUtils)
    testImplementation(projects.pulsarTestUtils)
    testImplementation(libs.pulsar.client.v5)
}