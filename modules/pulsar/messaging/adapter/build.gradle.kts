plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.pulsarUtils)
    api(projects.coreDomain)
    implementation(projects.pulsarMessagingInternals)
    implementation(projects.kotlinFailurePolicy)
    implementation(projects.loggerCore)
    implementation(projects.kotlinExtensions)
    testImplementation(projects.coreTestUtils)
    api(projects.messagingDomain)

    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.messagingTestUtils)
    testImplementation(projects.testUtils)
    // The v5 client implementation, for the decoding tests' real decode stack and broker; production code sees only the v5 API until the swap.
    testImplementation(libs.pulsar.client.v5)
    // A second strict JSON parser, the JSON fuzz target's independent oracle.
    testImplementation(platform(libs.jackson.bom))
    testImplementation(libs.jackson.core)
    // The services' real Avro schemas, which the decoding fuzz target runs over.
    testImplementation(libs.acme.avro.element.example)
    testImplementation(libs.acme.avro.modulith.example)
    // Pulsar's own decode stack, which the decoding tests drive directly, and its version.
    testImplementation(libs.pulsar.client.original)
}
// Lets a fuzzing failure be rerun with its seed: `-Dcodec.fuzz.seed=<seed>` or `-Ddecoding.fuzz.seed=<seed>` on the Gradle command line reaches the test JVM.
tasks.withType<Test>().configureEach {
    listOf("codec.fuzz.seed", "decoding.fuzz.seed").forEach { property -> providers.systemProperty(property).orNull?.let { systemProperty(property, it) } }
}
