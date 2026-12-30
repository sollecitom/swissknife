plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.pulsarUtils)
    // Pulsar's admin client, unshaded, because the admin helpers take and return its types; test and specification modules using them see the v4 API too.
    api(libs.pulsar.client.admin.original)
    api(libs.test.containers.pulsar)
    // For tests that cut or stall an established connection on their own schedule.
    api(libs.test.containers.toxiproxy)
    api(projects.coreTestUtils)
    api(projects.testContainersUtils)
    api(projects.testUtils)

    implementation(projects.pulsarMessagingInternals)
    implementation(projects.kotlinFailurePolicy)
}
