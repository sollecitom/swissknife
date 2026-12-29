plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.avroSerializationUtils)
    api(projects.pulsarUtils)

    implementation(projects.loggerCore)

    testImplementation(projects.coreTestUtils)
    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.kotlinFailurePolicy)
    // netty-tcnative is on its own 2.0.x line, which the workspace's floor for every io.netty artifact (4.2.18.Final) would force to a version that doesn't exist; these tests use no TLS.
    testImplementation(libs.pulsar.client.v5) { exclude(group = "io.netty", module = "netty-tcnative-boringssl-static") }
}