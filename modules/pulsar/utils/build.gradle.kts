plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    // Pulsar's v5 client: its API on the compile classpath, its implementation at run time.
    api(libs.pulsar.client.v5)
    api(libs.apache.avro.core)
    api(projects.coreDomain)
    api(projects.configurationDomain)
    api(projects.messagingDomain)
    api(projects.pulsarDomain)
    api(projects.readinessDomain)
    api(projects.jsonUtils)

    implementation(projects.loggerCore)
    implementation(projects.kotlinFailurePolicy)
    // The broker URL a client connects to, which v5 can't be asked for, for the readiness check to name.
    implementation(projects.pulsarMessagingInternals)

    testImplementation(projects.coreTestUtils)
    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.loggerTestUtils)
}