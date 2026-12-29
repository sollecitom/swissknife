plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.pulsar.client.admin) {
        exclude(group = "com.google.protobuf", module = "protobuf-java")
        // `bouncy-castle-bc` is an executable-packer jar that nests unpatched bcprov/bcpkix/bcutil jars under
        // `lib/`, so a version pin cannot reach them and every Bouncy Castle CVE stays reported against the image.
        // Nothing on the classpath references its `org.apache.pulsar.bcloader.BouncyCastleLoader` entry point, and
        // pulsar-client-admin already depends on the plain Bouncy Castle artifacts, which the version pins do reach.
        exclude(group = "org.apache.pulsar", module = "bouncy-castle-bc")
    }
    // Pulsar's v5 client: its API on the compile classpath, its implementation at run time. The admin client above goes to pulsar-test-utils with the rest of the swap.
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

    testImplementation(projects.coreTestUtils)
    testImplementation(projects.pulsarTestUtils)
    testImplementation(projects.loggerTestUtils)
}