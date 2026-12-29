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
}
// Lets a fuzzing failure be rerun with its seed: `-Dcodec.fuzz.seed=<seed>` on the Gradle command line reaches the test JVM.
tasks.withType<Test>().configureEach {
    providers.systemProperty("codec.fuzz.seed").orNull?.let { systemProperty("codec.fuzz.seed", it) }
}
