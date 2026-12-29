plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.pulsarUtils)
    api(projects.coreDomain)
    implementation(projects.loggerCore)
    implementation(projects.kotlinExtensions)
    testImplementation(projects.coreTestUtils)
    api(projects.messagingDomain)

    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.messagingTestUtils)
    testImplementation(projects.testUtils)
    // The v5 client implementation, for the decoding tests' real decode stack and broker; production code sees only the v5 API until the swap.
    testImplementation(libs.pulsar.client.v5)
    // Pulsar's own decode stack, which the decoding tests drive directly, and its version.
    testImplementation(libs.pulsar.client.original)
}
// Lets a fuzzing failure be rerun with its seed: `-Dcodec.fuzz.seed=<seed>` on the Gradle command line reaches the test JVM.
tasks.withType<Test>().configureEach {
    providers.systemProperty("codec.fuzz.seed").orNull?.let { systemProperty("codec.fuzz.seed", it) }
}
