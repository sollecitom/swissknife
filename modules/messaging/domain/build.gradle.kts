plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.coreUtils)
    api(projects.correlationCoreDomain)
    api(projects.loggerCore)
    implementation(projects.correlationLoggingUtils)
    api(projects.dddDomain)
    api(projects.readinessDomain)

    implementation(projects.dddLoggingUtils)

    testImplementation(projects.dddTestUtils)
    testImplementation(projects.messagingTestUtils)
    testImplementation(projects.loggingStandardSlf4jConfiguration)
}