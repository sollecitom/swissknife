plugins {
    id("sollecitom.kotlin-shared-http-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.lensCoreExtensions)
    api(platform(libs.http4k.bom))
    api(libs.http4k.ops.micrometer)
    api(libs.micrometer.registry.prometheus)
    api(projects.http4kServerUtils)
    api(projects.loggerCore)
    api(projects.configurationDomain)
    api(projects.correlationLoggingUtils)
    api(projects.dddDomain)
    api(projects.readinessDomain)
    api(projects.serviceReadinessHttp4k)
    api(projects.webApiDomain)
    api(projects.webApiJsonSerialization)

    implementation(libs.http4k.server.jetty)
    implementation(libs.prometheus.metrics.exposition.textformats)
    implementation(projects.kotlinExtensions)
    implementation(projects.lensCorrelationExtensions)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.testUtils)
    testImplementation(projects.coreTestUtils)
    testImplementation(projects.loggerTestUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
