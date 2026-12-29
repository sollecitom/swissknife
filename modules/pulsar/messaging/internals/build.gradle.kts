plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    // Pulsar's v5 client: its API, and its own classes, are this module's surface; v5 brings the v4 implementation at run time.
    api(libs.pulsar.client.v5)
    // The v4 API and implementation, on this module's compile classpath only: compileOnly isn't passed on, so every other module still sees only the v5 API.
    compileOnly(libs.pulsar.client.api)
    compileOnly(libs.pulsar.client.original)

    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.coreTestUtils)
    // The v4 classes the tests build IDs and clients with; compileOnly doesn't reach the tests.
    testImplementation(libs.pulsar.client.api)
    testImplementation(libs.pulsar.client.original)
    testImplementation(projects.testUtils)
}
